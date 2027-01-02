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
package com.codename1.backend;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/// An HTTP/1.1 server built around a reactor and a bounded worker pool.
///
/// The split is the whole design. A parked ParparVM thread costs about 243KB on
/// musl (see vm/benchmarks ThreadCost), so ten thousand connections cannot each
/// have one. Here an IDLE connection is a descriptor the reactor watches, and only
/// a connection with a request in flight occupies a worker. Workers are bounded, so
/// overload sheds as queueing rather than as memory exhaustion.
///
/// Once a worker owns a connection its descriptor is switched to BLOCKING mode, so
/// request parsing is a straight read loop rather than a resumable state machine.
/// That spends a worker per in-flight request to avoid a large amount of
/// complexity, and in-flight requests are the thing there are few of.
public final class HttpServer {
    /// What a handler receives. Header names are matched case-insensitively.
    ///
    /// The headers are NOT copied out of the request. They stay as offsets into
    /// the buffer the kernel filled, and [#getHeader] compares against those
    /// bytes -- so a handler that reads two headers allocates nothing, where
    /// building a map of Strings cost about 2.6KB per request and made char\[\] the
    /// single largest allocation in the server. [#getHeaders] still returns
    /// a Map, built on first call, for callers that want one.
    ///
    /// A Request is valid for the duration of [Handler#handle] and NOT
    /// beyond it. Both the byte array it was parsed from and the slice table that
    /// indexes it are reused -- the array by the reading thread, the table by the
    /// connection -- so a Request held past the handler describes whatever arrived
    /// next, not what it was built from.
    ///
    /// This corrects a claim that used to stand here, that the slices "stay valid
    /// for as long as the Request is held". That was never true: the table is
    /// `conn.slices`, reused by the very next request on the same connection. The
    /// zero-copy read added a second way for it to be false, which is what prompted
    /// reading the sentence carefully enough to notice it had always been wrong.
    ///
    /// The synchronous handler signature already makes the call the natural
    /// lifetime, so this documents the contract rather than narrowing one -- but
    /// anything that needs to outlive the handler must copy what it needs, and
    /// [#getHeaders] or [#getHeader] give Strings that are safe to keep.
    public static final class Request {
        // Not final because one Request is REUSED for every request on a
        // connection, which is the same trade the buffer and the slice table
        // already make and the reason a Request is documented as valid only for
        // the duration of Handler.handle. "Immutable to its handler" is the
        // property that matters and it still holds exactly: reset() runs while a
        // request is being PARSED, which is strictly before the handler is called
        // and strictly after the previous one returned.
        private String method;
        private String target;
        private String version;
        private String body;
        /// A body whose Content-Type is not text, as it arrived (after any
        /// Content-Encoding); null for a text body, which [#body] holds. See
        /// [#getBodyBytes].
        private byte[] bodyBytes;
        /// [#getBodyBytes] of a text body, encoded once on first ask.
        private byte[] encodedBody;
        /// The body array already checked to be UTF-8, compared by identity; see
        /// [#isBodyText].
        private byte[] textBytes;
        /// The parts of a multipart body, split on first ask; see [#getParts].
        private List parts;
        /// A binary body too large to keep in memory, on disk until [#release];
        /// null when the body is in [#body] or [#bodyBytes]. See [#getBodyStream].
        private Spool bodySpool;
        /// The connection this request arrived on; null for HTTP/2, see respond.
        private Conn conn;
        /// The connection that may copy its next body into this request's array,
        /// until [#getBodyBytes] hands the array out; see readRequest.
        private Conn bodyOwner;
        /// The bytes the header block was read from.
        private byte[] raw;
        /// nameStart, nameLength, valueStart, valueLength per header, in order.
        private int[] slices;
        private int headerCount;
        private Map headers;
        /// Where the request target sits inside [#raw].
        ///
        /// Kept so a router can match on the bytes the parser already has. Matching
        /// on getTarget() means comparing Strings, and the generated router is the
        /// one caller that runs for every request on every route, so it is worth not
        /// asking it to.
        private int targetStart;
        private int targetLength;
        /// Computed on first use; -1 until then. Reset with the rest of the Request.
        private int pathLength = -1;
        /// The target with percent-encoded UNRESERVED octets resolved, or null when
        /// it carried none and the raw bytes are already canonical.
        ///
        /// RFC 3986 calls %6D and "m" the same character, so /users/%6De and
        /// /users/me are one URI spelled two ways. Route selection compares bytes,
        /// so without this the literal route missed and a sibling pattern route
        /// caught it instead -- /users/me and /users/{id} are different handlers,
        /// and choosing between them by spelling is how a check on one of them gets
        /// walked around. An encoded SLASH is deliberately left alone: %2F is not a
        /// segment boundary, and resolving it would invent one.
        ///
        /// Built only when such an escape is actually there, so an ordinary
        /// target stays on the zero-allocation path the comment above describes.
        private byte[] canonicalTarget;
        private int canonicalLength;
        private boolean canonicalChecked;
        /// The sessions of the server serving this request; set by Backend.
        Sessions sessions;
        /// What a handler or the server attached to this request; see
        /// [#getAttribute]. Null until the first set, so a request that never
        /// carries one allocates nothing.
        private Map attributes;
        /// See [#endedSessions].
        private List endedSessions;
        /// The sessions this request counts as using; see Sessions.enter.
        List sessionsInUse;
        /// The id each of those sessions had when this request found it, so its
        /// end can tell a rotation of its own from one another request made.
        Map sessionIdsFound;
        /// This request's session once looked up; see [#getSession(boolean)].
        private HttpSession session;
        private boolean sessionResolved;
        /// The request's request-scoped beans, by the slot the build gave each.
        private Object[] scopedBeans;
        /// The descriptor of the connection this request arrived on; -1 for a
        /// request that arrived on none, which a test dispatching in process
        /// makes.
        int peerFd = -1;
        /// Whether this server terminated TLS for the connection.
        boolean overTls;
        // The connection's TLS session, for the client certificate; 0 in plaintext.
        long tlsSession;
        private boolean certificateResolved;
        private byte[] peerCertificate;
        private boolean peerCertificateVerified;
        /// Whose word is taken for the forwarding headers; null for nobody's.
        ForwardedHeaders forwarded;
        /// The peer's address once asked for; see [#getPeerAddress].
        private byte[] peerBytes;
        private boolean peerResolved;

        Request(String method, String target, String version, byte[] raw, int[] slices,
                int headerCount, String body) {
            this(method, target, version, raw, slices, headerCount, body, 0, 0);
        }

        Request(String method, String target, String version, byte[] raw, int[] slices,
                int headerCount, String body, int targetStart, int targetLength) {
            this.method = method;
            this.target = target;
            this.version = version;
            this.raw = raw;
            this.slices = slices;
            this.headerCount = headerCount;
            this.body = body;
            this.targetStart = targetStart;
            this.targetLength = targetLength;
            this.pathLength = -1;
        }

        /// True when the request PATH is exactly these bytes.
        ///
        /// The path, not the target: everything from `?` onwards is the query string
        /// and is not part of the route. A router that compared the whole target
        /// would match `/healthz` and miss `/healthz?probe=1`, which is the same
        /// request.
        ///
        /// For the generated router, which holds each route as a byte\[\] constant. No
        /// String is built and nothing is hashed: it is a length test and a compare
        /// against the buffer the request was parsed from. Falls back to comparing
        /// the target String when the slice is not available, which is the HTTP/2
        /// path -- there the target came from HPACK rather than from a byte range.
        public boolean pathIs(byte[] path) {
            if (path == null) {
                return false;
            }
            int length = pathByteLength();
            if (path.length != length) {
                return false;
            }
            return regionEquals(path, 0, length);
        }

        /// As [#pathIs], for a route that continues into a path variable.
        public boolean pathStartsWith(byte[] prefix) {
            if (prefix == null || prefix.length > pathByteLength()) {
                return false;
            }
            return regionEquals(prefix, 0, prefix.length);
        }

        /// The path from `from` onwards, as text. Allocates, so a matched route only.
        ///
        /// Percent escapes are left alone. The router decodes the segments it binds,
        /// because decoding first would let an encoded `/` invent a segment boundary
        /// that the client never sent.
        public String pathFrom(int from) {
            int length = pathByteLength();
            if (from >= length) {
                return "";
            }
            // The canonical bytes when there are any: the offsets a caller has are
            // positions in the path THIS returns, and pathIs and pathStartsWith
            // compare against the same bytes. Reading raw here instead would hand
            // back a slice measured in one spelling and indexed in the other.
            canonicalize();
            if (canonicalTarget != null) {
                return asciiString(canonicalTarget, from, length - from);
            }
            if (targetLength <= 0 || raw == null) {
                return target.substring(from, length);
            }
            return asciiString(raw, targetStart + from, length - from);
        }

        /// The path's length in bytes -- the target up to `?` -- without building it.
        public int pathByteLength() {
            if (pathLength >= 0) {
                return pathLength;
            }
            int length = targetByteLength();
            int found = length;
            for (int iter = 0 ; iter < length ; iter++) {
                if (byteAt(iter) == '?') {
                    found = iter;
                    break;
                }
            }
            pathLength = found;
            return found;
        }

        /// A query parameter's decoded value, or null when the request did not send
        /// it. An empty `?flag=` is present with an empty value, which is not the
        /// same as absent, and callers that offer a default depend on the difference.
        public String queryParam(String name) {
            int length = targetByteLength();
            int pos = pathByteLength();
            if (pos >= length || name == null) {
                return null;
            }
            pos++; // the '?' itself
            while (pos <= length) {
                int end = pos;
                while (end < length && byteAt(end) != '&') {
                    end++;
                }
                int eq = pos;
                while (eq < end && byteAt(eq) != '=') {
                    eq++;
                }
                if (nameEquals(name, pos, eq)) {
                    return percentDecode(eq < end ? eq + 1 : end, end);
                }
                pos = end + 1;
            }
            return null;
        }

        /// Every value of a repeated query parameter, in the order sent:
        /// `?tag=a&tag=b` is `[a, b]`. Empty when the request did not send it.
        public List<String> queryParams(String name) {
            List<String> out = new ArrayList<String>();
            int length = targetByteLength();
            int pos = pathByteLength();
            if (pos >= length || name == null) {
                return out;
            }
            pos++;
            while (pos <= length) {
                int end = pos;
                while (end < length && byteAt(end) != '&') {
                    end++;
                }
                int eq = pos;
                while (eq < end && byteAt(eq) != '=') {
                    eq++;
                }
                if (nameEquals(name, pos, eq)) {
                    out.add(percentDecode(eq < end ? eq + 1 : end, end));
                }
                pos = end + 1;
            }
            return out;
        }

        /// One byte of the request target, from whichever form this Request holds.
        ///
        /// The String form is one char per OCTET -- the h2 natives build it with
        /// newStringFromAsciiLen, as the HTTP/1 parser reads its bytes -- so
        /// narrowing here recovers exactly what arrived. It is not a UTF-16 string
        /// being truncated: decoding those octets into characters anywhere upstream
        /// would make this return bytes the client never sent, which is what a
        /// UTF-8 decode of :path did.
        private int byteAt(int index) {
            canonicalize();
            if (canonicalTarget != null) {
                return canonicalTarget[index] & 0xff;
            }
            return rawByteAt(index);
        }

        private int rawByteAt(int index) {
            if (targetLength > 0 && raw != null) {
                return raw[targetStart + index] & 0xff;
            }
            return target.charAt(index) & 0xff;
        }

        private int rawTargetLength() {
            return targetLength > 0 ? targetLength
                                    : (target == null ? 0 : target.length());
        }

        /// The target's length in bytes, after normalizing if it needed it.
        private int targetByteLength() {
            canonicalize();
            return canonicalTarget != null ? canonicalLength : rawTargetLength();
        }

        /// Resolves percent-encoded unreserved octets, once, and only when there is
        /// at least one. See canonicalTarget.
        private void canonicalize() {
            if (canonicalChecked) {
                return;
            }
            canonicalChecked = true;
            int length = rawTargetLength();
            boolean needed = false;
            for (int iter = 0 ; iter + 2 < length ; iter++) {
                if (rawByteAt(iter) != '%') {
                    continue;
                }
                int hi = hexDigit(rawByteAt(iter + 1));
                int lo = hexDigit(rawByteAt(iter + 2));
                if (hi < 0 || lo < 0) {
                    continue;
                }
                // A RETAINED ESCAPE STILL NEEDS ITS CASE SETTLED. %2F and %2f are
                // the same octet to RFC 3986 6.2.2.1, which normalises the digits
                // to upper case for exactly this reason -- so a literal route
                // declared with one spelling was missed by the other, and a
                // request that changed nothing but the case of a hex digit fell
                // past a protected route into whatever dynamic one followed it.
                if (isUnreservedByte((hi << 4) | lo) || isLowerHex(rawByteAt(iter + 1))
                        || isLowerHex(rawByteAt(iter + 2))) {
                    needed = true;
                    break;
                }
            }
            if (!needed) {
                return;             // already canonical; nothing allocated
            }
            byte[] out = new byte[length];
            int count = 0;
            int pos = 0;
            while (pos < length) {
                int c = rawByteAt(pos);
                if (c == '%' && pos + 2 < length) {
                    int hi = hexDigit(rawByteAt(pos + 1));
                    int lo = hexDigit(rawByteAt(pos + 2));
                    if (hi >= 0 && lo >= 0) {
                        int decoded = (hi << 4) | lo;
                        if (isUnreservedByte(decoded)) {
                            out[count++] = (byte) decoded;
                            pos += 3;
                            continue;
                        }
                        // Kept encoded, and kept in ONE spelling.
                        out[count++] = (byte) '%';
                        out[count++] = (byte) upperHex(rawByteAt(pos + 1));
                        out[count++] = (byte) upperHex(rawByteAt(pos + 2));
                        pos += 3;
                        continue;
                    }
                }
                out[count++] = (byte) c;
                pos++;
            }
            canonicalTarget = out;
            canonicalLength = count;
        }

        private static boolean isLowerHex(int c) {
            return c >= 'a' && c <= 'f';
        }

        private static int upperHex(int c) {
            return isLowerHex(c) ? c - ('a' - 'A') : c;
        }

        /// ALPHA / DIGIT / "-" / "." / "_" / "~", the RFC 3986 unreserved set.
        private static boolean isUnreservedByte(int c) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~';
        }

        private boolean regionEquals(byte[] expected, int from, int length) {
            for (int iter = 0 ; iter < length ; iter++) {
                if (byteAt(from + iter) != (expected[iter] & 0xff)) {
                    return false;
                }
            }
            return true;
        }

        /// Compares a parameter name against the raw bytes, decoding escapes in the
        /// request as it goes. Names are rarely encoded, but comparing an encoded
        /// name against a plain one would silently miss the parameter.
        private boolean nameEquals(String name, int from, int to) {
            // A DECODED OCTET is compared below, so the thing it is compared
            // against has to be an octet too. For a non-ASCII name it is not:
            // "cafe" with an acute e arrives as caf%C3%A9, whose octets are 0xC3
            // 0xA9, while the Java char is 0xE9 -- no octet ever equals it, and
            // the parameter reads as absent even though the client sent it
            // exactly as every client encodes it. Such a name is compared
            // against its UTF-8 bytes instead. ASCII names, which is nearly all
            // of them, keep the character path: it is identical for them and
            // allocates nothing on a per-request code path.
            byte[] utf8 = null;
            for (int iter = 0 ; iter < name.length() ; iter++) {
                if (name.charAt(iter) > 0x7f) {
                    try {
                        utf8 = name.getBytes("UTF-8");
                    } catch (IOException err) {
                        return false;   // it cannot be encoded, so it cannot match
                    }
                    break;
                }
            }
            int wanted = utf8 == null ? name.length() : utf8.length;
            int index = 0;
            int pos = from;
            while (pos < to) {
                int c = byteAt(pos);
                int width = 1;
                if (c == '%' && pos + 2 < to) {
                    int hi = hexDigit(byteAt(pos + 1));
                    int lo = hexDigit(byteAt(pos + 2));
                    if (hi >= 0 && lo >= 0) {
                        c = (hi << 4) | lo;
                        width = 3;
                    }
                } else if (c == '+') {
                    c = ' ';
                }
                int want = index >= wanted ? -1
                        : (utf8 == null ? (name.charAt(index) & 0xff) : (utf8[index] & 0xff));
                if (want != c) {
                    return false;
                }
                index++;
                pos += width;
            }
            return index == wanted;
        }

        /// Decodes one query value. The octets are gathered and decoded as a run,
        /// because a percent escape carries one byte of UTF-8 and a character built
        /// from a single byte at a time is mojibake for everything above ASCII.
        private String percentDecode(int from, int to) {
            byte[] out = new byte[to - from];
            int length = 0;
            int pos = from;
            while (pos < to) {
                int c = byteAt(pos);
                if (c == '%' && pos + 2 < to) {
                    int hi = hexDigit(byteAt(pos + 1));
                    int lo = hexDigit(byteAt(pos + 2));
                    if (hi >= 0 && lo >= 0) {
                        out[length++] = (byte) ((hi << 4) | lo);
                        pos += 3;
                        continue;
                    }
                } else if (c == '+') {
                    c = ' ';
                }
                out[length++] = (byte) c;
                pos++;
            }
            // Malformed sequences decode to U+FFFD, as they always did; what goes
            // is the fallback to the platform charset, which on the JVM arm was a
            // second, different decoding of the same bytes.
            return Utf8.decode(out, 0, length);
        }

        private static int hexDigit(int c) {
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

        /// A Response for this request WITHOUT allocating one.
        ///
        /// Returns the connection's single Response, re-pointed to these values. It
        /// is valid for the duration of [Handler#handle] and not beyond it --
        /// the same contract this Request already carries, and for the same reason:
        /// the next request on this connection reuses it.
        ///
        /// Why it exists: on a route that allocates nothing else, the Response was
        /// the last per-request allocation, and allocation is what drives both the
        /// collector's frequency and its footprint. Removing it measured a 15x
        /// better p99 and an 8x smaller resident set at the same throughput.
        ///
        /// `new Response(...)` still works and still allocates; a handler that
        /// needs its Response to outlive the call must use it.
        /// An error the generated router answers on its own -- a malformed
        /// request target, a body or parameter it cannot bind, an unsupported
        /// content type -- rather than the application's handler. The
        /// application's error route (`cn1.server.error.path`) is given the
        /// request in its place, as Spring Boot forwards these to its error
        /// controller; with no such route this answer is sent (issue 6310).
        /// Generated code calls it; a handler answering an error of its own uses
        /// [#respond], which is sent as it is.
        public Response frameworkError(int status, String message) {
            return frameworkError(status, "text/plain; charset=utf-8", utf8Bytes(message));
        }

        /// [#frameworkError(int, String)] with the body already encoded.
        public Response frameworkError(int status, String contentType, byte[] body) {
            Response response = respond(status, contentType, body);
            response.frameworkError = true;
            return response;
        }

        private static byte[] utf8Bytes(String text) {
            try {
                return text.getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException err) {
                throw new IllegalStateException(err.toString(), err);
            }
        }

        public Response respond(int status, String contentType, byte[] body) {
            if (conn == null) {
                return new Response(status, contentType, body);   // HTTP/2 path
            }
            if (conn.pooledResponse == null) {
                conn.pooledResponse = new Response(status, contentType, body);
            } else {
                conn.pooledResponse.reset(status, contentType,
                        body == null ? EMPTY_BODY : body, -1, 0, 0, null);
            }
            return conn.pooledResponse;
        }

        /// A JSON response on the connection's pooled Response, serialised straight
        /// from the value.
        ///
        /// The deferred-JSON path already avoided every copy on the body side --
        /// Json.write goes into the connection's reusable ByteSink, so nothing
        /// materialises a byte\[\] or a String -- but Response.jsonValue is a static
        /// that allocates a fresh Response per call, and that was the ONLY thing the
        /// route allocated. Profiled over 10.8M requests: 88.1 bytes each, all of it
        /// one HttpServer.Response, count 10789601 against 10789541 requests. The
        /// plaintext route had already been pooled and sat at 0.1 bytes per request.
        ///
        /// That is worth removing because of what allocation costs HERE rather than
        /// what it costs to allocate: the collector shares the server's cores, so a
        /// route that allocates pays for cycles in its tail. fasthttp on the same
        /// body allocates about 16 bytes per request and collects three times a
        /// second; this route was collecting thirteen to eighteen times a second.
        ///
        /// reset() clears deferredJson and hasDeferredJson, so a pooled Response
        /// reused for a plain body cannot carry a stale value into the next
        /// response -- which is the failure this would otherwise invite.
        public Response respondJson(int status, Object value) {
            if (conn == null) {
                return Response.jsonValue(status, value);   // HTTP/2 path, as respond() does
            }
            if (conn.pooledResponse == null) {
                conn.pooledResponse = new Response(status, JSON_CONTENT_TYPE,
                        EMPTY_BODY, -1, 0, 0, null);
            } else {
                conn.pooledResponse.reset(status, JSON_CONTENT_TYPE,
                        EMPTY_BODY, -1, 0, 0, null);
            }
            conn.pooledResponse.deferredJson = value;
            conn.pooledResponse.hasDeferredJson = true;
            return conn.pooledResponse;
        }

        /// [#respondJson(int, Object)] written by `encoder` rather than by
        /// inspecting the value. The form a generated controller uses: the encoder
        /// is a static of the route, so answering allocates nothing beyond what the
        /// handler returned. `value` must not be null.
        public Response respondJson(int status, Object value, Json.Encoder encoder) {
            Response r = respondJson(status, value);
            r.deferredEncoder = encoder;
            return r;
        }

        /// DIAGNOSTIC: the connection's Response exactly as the last request left
        /// it, or null the first time. Separates the allocation pooling saves from
        /// the field writes it adds -- see the bench demo's RESPONSE_MODE.
        public Response presetResponse() {
            return conn == null ? null : conn.pooledResponse;
        }

        /// Re-points this Request at a freshly parsed request. Every field is
        /// assigned, with no "unchanged" case: a field left behind describes the
        /// PREVIOUS request on this connection, and headers is the one that would
        /// hurt -- it caches a Map built on demand by getHeaders, so carrying it
        /// over would answer one request's header lookups with another's. That is
        /// a wrong answer rather than a crash, which is why it is assigned here
        /// unconditionally instead of being cleared at some later point.
        void reset(Conn conn, String method, String target, String version, byte[] raw,
                   int[] slices, int headerCount, String body) {
            reset(conn, method, target, version, raw, slices, headerCount, body, 0, 0);
        }

        /// Drops what this request pointed at, once it has been answered.
        ///
        /// This object is pooled per connection and re-pointed by reset() for the
        /// next request, so between the two it goes on referencing the LAST one:
        /// the buffer the headers were sliced from, and the decoded body, which for
        /// an upload is the whole of it. Every field cleared here is assigned again
        /// by reset() before anything reads it.
        void releaseRetained() {
            release();
            this.raw = null;
            this.slices = null;
            this.body = null;
            this.bodyBytes = null;
            this.encodedBody = null;
            this.textBytes = null;
            this.parts = null;
            this.headers = null;
            this.session = null;
            this.sessionResolved = false;
            this.scopedBeans = null;
            this.sessions = null;
            this.peerFd = -1;
            this.overTls = false;
            this.tlsSession = 0;
            this.certificateResolved = false;
            this.peerCertificate = null;
            this.peerCertificateVerified = false;
            this.forwarded = null;
            this.peerBytes = null;
            this.peerResolved = false;
            this.endedSessions = null;
            this.sessionsInUse = null;
            this.sessionIdsFound = null;
            this.attributes = null;
        }

        /// The peer of a request dispatched without a connection (MockMvc's), which
        /// Spring's mock gives as 127.0.0.1 and code reading [#getRemoteAddress]
        /// relies on; a request off a listener resolves its socket's instead.
        void simulatedPeer(byte[] address) {
            peerBytes = address;
            peerResolved = true;
        }

        private byte[] peer() {
            if (!peerResolved) {
                peerResolved = true;
                peerBytes = peerFd < 0 ? null : ServerSocket.peerAddress(peerFd);
            }
            return peerBytes;
        }

        /// The address of the other end of the connection this request arrived
        /// on: the client's when it connected directly, a load balancer's when
        /// it did not. See [#getRemoteAddress] for the one to act on.
        ///
        /// @return the address as text, or null for a request that arrived on
        /// no connection
        public String getPeerAddress() {
            return ForwardedHeaders.format(peer());
        }

        /// The address of the client this request is from.
        ///
        /// That is the other end of the connection, unless this server was told
        /// it sits behind proxies and the connection is one of theirs. Then it
        /// is what `X-Forwarded-For` says, read from the right past every
        /// trusted proxy. From any other connection the header is ignored: it
        /// is the client's own claim about itself.
        ///
        /// | Property | Meaning |
        /// |---|---|
        /// | `cn1.server.forwardHeaders` | `true` to read the forwarding headers at all; `false` unless set. |
        /// | `cn1.server.trustedProxies` | The proxies, as addresses and CIDR ranges separated by commas. Unless explicitly listed, no peer is trusted, including loopback and private addresses. |
        ///
        /// IPv4 is dotted, IPv6 is eight groups of hexadecimal without `::`, and
        /// an IPv4 address carried in IPv6 is written as IPv4 -- one spelling
        /// per address, so the text can be a key.
        ///
        /// @return the address, or null for a request that arrived on no
        /// connection
        public String getRemoteAddress() {
            byte[] peer = peer();
            if (peer == null || forwarded == null) {
                return ForwardedHeaders.format(peer);
            }
            return ForwardedHeaders.format(forwarded.client(peer, getHeader("X-Forwarded-For")));
        }

        /// The certificate the client authenticated the connection with, as
        /// DER, or null when it presented none.
        ///
        /// With TLS terminated here, that is the handshake's (see
        /// `cn1.server.tls.clientAuth`). Behind a TLS-terminating proxy, it is
        /// what a trusted proxy forwarded in the header
        /// `cn1.server.clientCertificateHeader` names; from any other peer
        /// that header is ignored, because it is the client's own claim.
        public byte[] getPeerCertificate() {
            resolveCertificate();
            return peerCertificate == null ? null : (byte[]) peerCertificate.clone();
        }

        /// Whether [#getPeerCertificate] chained to a trusted certificate
        /// authority: `cn1.server.tls.clientCa` here, or the proxy's own
        /// check, which it reports in `cn1.server.clientCertificateVerifyHeader`.
        public boolean isPeerCertificateVerified() {
            resolveCertificate();
            return peerCertificateVerified;
        }

        private void resolveCertificate() {
            if (certificateResolved) {
                return;
            }
            certificateResolved = true;
            if (tlsSession != 0) {
                peerCertificate = Tls.peerCertificate(tlsSession);
                peerCertificateVerified = peerCertificate != null && Tls.peerVerified(tlsSession);
                return;
            }
            if (forwarded == null || forwarded.certificateHeader() == null || !forwarded.trusts(peer())) {
                return;
            }
            String header = getHeader(forwarded.certificateHeader());
            if (header == null) {
                return;
            }
            peerCertificate = ForwardedHeaders.certificate(header);
            String verify = forwarded.certificateVerifyHeader() == null ? null
                    : getHeader(forwarded.certificateVerifyHeader());
            peerCertificateVerified = peerCertificate != null && "SUCCESS".equals(verify);
        }

        /// Whether the client reached this request's server over TLS: this
        /// server terminated it, or a trusted proxy did and says so in
        /// `X-Forwarded-Proto`. The header is believed under the rule
        /// [#getRemoteAddress] believes `X-Forwarded-For` under.
        public boolean isSecure() {
            if (overTls) {
                return true;
            }
            return forwarded != null
                    && forwarded.secure(peer(), getHeader("X-Forwarded-Proto"));
        }

        /// Answers this request as one that presented no session cookie: an
        /// in-process dispatch runs as a principal it was handed, and must not
        /// pick up the session a forwarded Cookie header names.
        void ignoreSessionCookie() {
            sessionResolved = true;
            session = null;
        }

        /// The session of this request, creating one if it has none.
        public HttpSession getSession() {
            return getSession(true);
        }

        /// The session this request belongs to: the one its cookie names, or, with
        /// `create` set and no valid cookie, a new one the response will
        /// send a cookie for. Null when there is none and `create` is false.
        /// See [HttpSession] for the cookie and where sessions are kept.
        public HttpSession getSession(boolean create) {
            if (sessionResolved && session != null && !session.isValid()) {
                // Invalidated earlier in this request: it is not the session any
                // more. Kept aside so the end of the request still deletes it and
                // clears its cookie; a lookup now answers as if there were none,
                // and create starts a new one.
                if (endedSessions == null) {
                    endedSessions = new ArrayList(1);
                }
                endedSessions.add(session);
                session = null;
            }
            if (sessionResolved && (session != null || !create)) {
                return session;
            }
            if (sessions == null) {
                // Sessions are stored, and their cookie sent, when a Backend
                // finishes the request; a bare HttpServer has nothing that would,
                // so a session here would silently never persist.
                throw new IllegalStateException("Sessions need a server started with "
                        + "Backend.builder(), which stores them and sends their cookie");
            }
            Sessions owner = sessions;
            String presented = sessionResolved ? null
                    : Sessions.cookieValue(getHeader("cookie"), owner.getCookieName());
            try {
                session = owner.find(presented, create);
            } catch (IOException err) {
                throw new IllegalStateException("The session store failed: "
                        + err.getMessage(), err);
            }
            sessionResolved = true;
            if (session != null) {
                // Found under the cookie it was looked up by; a session this
                // request created was found under its own id.
                owner.enter(this, session, session.isNew() || presented == null
                        ? session.getId() : presented);
            }
            return session;
        }

        /// The value of one cookie the client sent, or null.
        public String getCookie(String name) {
            return Sessions.cookieValue(getHeader("cookie"), name);
        }

        /// Forgets the session this request resolved, once it has been stored and
        /// released, so a later lookup on the same request starts again. A
        /// WebSocket handshake is looked at twice -- by the upgrade guard and then
        /// by a fallback router -- and each finishes the sessions it used.
        void forgetSession() {
            this.session = null;
            this.sessionResolved = false;
            this.endedSessions = null;
        }

        /// The session, if this request looked it up.
        HttpSession resolvedSession() {
            return session;
        }

        /// The sessions this request invalidated and then replaced, oldest first,
        /// or null. All of them: one request can end a session, start another and
        /// end that too, and each has to be deleted when it finishes.
        List endedSessions() {
            return endedSessions;
        }

        /// This request's request-scoped beans, grown to hold at least
        /// `count`. Called by generated code.
        Object[] scopedBeans(int count) {
            if (scopedBeans == null || scopedBeans.length < count) {
                Object[] grown = new Object[count];
                if (scopedBeans != null) {
                    System.arraycopy(scopedBeans, 0, grown, 0, scopedBeans.length);
                }
                scopedBeans = grown;
            }
            return scopedBeans;
        }

        /// The request's beans, handed over for destruction and forgotten.
        Object[] takeScopedBeans() {
            Object[] out = scopedBeans;
            scopedBeans = null;
            return out;
        }

        /// The body, once it has been read. The only field that is not known when
        /// the header block is parsed, and the only one readRequest assigns after
        /// it -- see the comment there for why the rest must not be reassigned.
        void setBody(String value) {
            this.body = value;
        }

        /// The body as [#bodyContent] decided it: text, or bytes, never both.
        void setBody(String text, byte[] binary) {
            release();
            this.body = text;
            this.bodyBytes = binary;
            this.encodedBody = null;
            this.parts = null;
        }

        /// A binary body that was spooled while it arrived. The request owns it
        /// from here and closes it in [#release].
        void setBody(Spool spooled) {
            release();
            this.body = null;
            this.bodyBytes = null;
            this.encodedBody = null;
            this.textBytes = null;
            this.parts = null;
            this.bodySpool = spooled;
        }

        /// Ends this request's hold on a spooled body, deleting its file. The
        /// server calls it when the exchange is over -- answered, failed, or the
        /// peer gone -- so streams handed out by [#getBodyStream] and
        /// [Part#getInputStream] stop working then.
        void release() {
            if (bodySpool != null) {
                bodySpool.close();
                bodySpool = null;
                parts = null;
            }
        }

        void reset(Conn conn, String method, String target, String version, byte[] raw,
                   int[] slices, int headerCount, String body,
                   int targetStart, int targetLength) {
            this.conn = conn;
            this.method = method;
            this.target = target;
            this.version = version;
            this.raw = raw;
            this.slices = slices;
            this.headerCount = headerCount;
            // A spool the previous request on this connection left is closed
            // here at the latest; the serving loop's finally normally has.
            release();
            this.body = body;
            this.bodyBytes = null;
            this.textBytes = null;
            this.encodedBody = null;
            this.parts = null;
            this.headers = null;
            this.targetStart = targetStart;
            this.targetLength = targetLength;
            // Recomputed for this request. A stale value would give the next request
            // on this connection the previous one's path length.
            this.pathLength = -1;
            this.canonicalTarget = null;
            this.canonicalLength = 0;
            this.canonicalChecked = false;
            this.session = null;
            this.sessionResolved = false;
            this.scopedBeans = null;
            this.sessions = null;
            this.peerFd = -1;
            this.overTls = false;
            this.tlsSession = 0;
            this.certificateResolved = false;
            this.peerCertificate = null;
            this.peerCertificateVerified = false;
            this.forwarded = null;
            this.peerBytes = null;
            this.peerResolved = false;
            this.endedSessions = null;
            this.sessionsInUse = null;
            this.sessionIdsFound = null;
            this.attributes = null;
        }

        /// For HTTP/2, whose headers arrive already decoded from the HPACK state --
        /// there is no request buffer to slice into, so the map IS the
        /// representation and every lookup below falls back to it.
        /// The same, for a body [#bodyContent] has already split into text or bytes.
        Request(String method, String target, String version, Map headers, String body,
                byte[] binary) {
            this(method, target, version, headers, body);
            this.bodyBytes = binary;
        }

        /// A request built by hand, for a unit test of a [Handler], a filter or an
        /// interceptor that never goes through a listener. `headers` may be null;
        /// its names are matched in any case, as a listener's are. `body` may be
        /// null too. Nothing about it is pooled or valid only for one call.
        public static Request of(String method, String target, Map<String, String> headers, byte[] body) {
            if (method == null || target == null) {
                throw new IllegalArgumentException("A request needs a method and a target");
            }
            Map folded = new LinkedHashMap();
            if (headers != null) {
                for (Map.Entry<String, String> h : headers.entrySet()) {
                    folded.put(asciiLower(h.getKey()), h.getValue());
                }
            }
            byte[] copy = body == null ? null : body.clone();
            return new Request(method, target, "HTTP/1.1", folded,
                    copy == null ? null : new String(copy, java.nio.charset.StandardCharsets.UTF_8), copy);
        }

        Request(String method, String target, String version, Map headers, String body) {
            // pathLength is NOT set here, and does not need to be: it carries a
            // field initializer (= -1) and javac copies those into every
            // constructor -- this one's bytecode opens with iconst_m1/putfield.
            // The sibling constructor assigns it again explicitly, which makes
            // this one look like it forgot; a review has already read it that way
            // once and filed it as "every HTTP/2 route 404s", which it does not.
            this.method = method;
            this.target = target;
            this.version = version;
            this.raw = null;
            this.slices = null;
            this.headerCount = 0;
            this.headers = headers;
            this.body = body;
        }

        /// "HTTP/1.1" or "HTTP/1.0". The two differ on whether keep-alive is the default.
        public String getVersion() {
            return version;
        }

        public String getMethod() {
            return method;
        }

        /// Path plus query string, exactly as it arrived.
        public String getTarget() {
            return target;
        }

        /// A value attached to this request by name, or null: what the server
        /// records for an error dispatch (the
        /// [com.codename1.backend.web.RequestDispatcher] names), or what one
        /// filter or interceptor leaves for the handler, as a servlet request
        /// attribute does. Lives only as long as the request.
        public Object getAttribute(String name) {
            return attributes == null ? null : attributes.get(name);
        }

        /// The body limit of the route this request is for, from its head, or
        /// -1 for the server's own; see [BodyLimits].
        long bodyLimit = -1;

        /// The chain serving this request, set when it starts to; null for a
        /// request no Backend serves.
        Dispatching dispatching;

        /// Answers this request as the application would answer it at `path`
        /// -- a route, a static file -- as a servlet forward does: the same
        /// request object, so its session, attributes and scoped beans carry
        /// over, and the method and query kept. Spring's `forward:` view and
        /// view controller (`/console/` -> `forward:/console/index.html`).
        ///
        /// The security filters ran for the request as it arrived and are not
        /// run again for `path`: the target is the application's choice, never
        /// the client's, so forward only to what the arriving path may see.
        /// [com.codename1.backend.web.RequestDispatcher#FORWARD_REQUEST_URI]
        /// carries the path the request arrived at.
        ///
        /// @param path where to dispatch, starting with `/`; a query on it
        ///        replaces the request's own
        /// @return the answer there, or a 404 when nothing serves `path`
        /// @throws IllegalStateException off a served request, or forwarding
        ///         more than 8 deep (a forward loop)
        public Response forward(String path) throws Exception {
            if (path == null || !path.startsWith("/") || path.startsWith("//")) {
                throw new IllegalArgumentException("a forward needs a path on this server, "
                        + "starting with a single '/': " + path);
            }
            Dispatching chain = dispatching;
            if (chain == null) {
                throw new IllegalStateException("this request is not being served by a Backend");
            }
            Object depth = getAttribute(FORWARD_DEPTH);
            int deep = depth instanceof Integer ? ((Integer) depth).intValue() : 0;
            if (deep >= 8) {
                throw new IllegalStateException("forwarded more than 8 times; a forward loop "
                        + "ending at " + path);
            }
            String arrived = getTarget();
            int query = arrived == null ? -1 : arrived.indexOf('?');
            String newTarget = path.indexOf('?') >= 0 || query < 0 ? path
                    : path + arrived.substring(query);
            if (getAttribute(com.codename1.backend.web.RequestDispatcher.FORWARD_REQUEST_URI) == null) {
                setAttribute(com.codename1.backend.web.RequestDispatcher.FORWARD_REQUEST_URI,
                        query < 0 ? arrived : arrived.substring(0, query));
            }
            setAttribute(FORWARD_DEPTH, Integer.valueOf(deep + 1));
            Object[] saved = retarget(newTarget);
            try {
                Response answer = chain.forward(this, newTarget);
                return answer != null ? answer : Response.text(404, "Not Found");
            } finally {
                restoreTarget(saved);
                setAttribute(FORWARD_DEPTH, deep == 0 ? null : Integer.valueOf(deep));
            }
        }

        private static final String FORWARD_DEPTH = "cn1.forward.depth";

        /// Attaches `value` under `name`; null removes it.
        public void setAttribute(String name, Object value) {
            if (value == null) {
                if (attributes != null) {
                    attributes.remove(name);
                }
                return;
            }
            if (attributes == null) {
                attributes = new LinkedHashMap();
            }
            attributes.put(name, value);
        }

        /// Points this request at `newTarget` for an internal dispatch -- the
        /// error page a path nothing served is forwarded to -- and returns what
        /// [#restoreTarget] needs to put it back. The same object rather than a
        /// copy, so the dispatch keeps the request's session, connection and
        /// scoped beans, as a servlet forward does.
        Object[] retarget(String newTarget) {
            Object[] saved = new Object[] {target,
                    new int[] {targetStart, targetLength, pathLength, canonicalLength,
                            canonicalChecked ? 1 : 0}, canonicalTarget};
            this.target = newTarget;
            // Zero length makes every byte read come from the String target.
            this.targetStart = 0;
            this.targetLength = 0;
            this.pathLength = -1;
            this.canonicalTarget = null;
            this.canonicalLength = 0;
            this.canonicalChecked = false;
            return saved;
        }

        /// Swaps the method for an error dispatch; returns the one it replaced.
        String remethod(String newMethod) {
            String was = method;
            method = newMethod;
            return was;
        }

        /// Undoes [#retarget].
        void restoreTarget(Object[] saved) {
            this.target = (String) saved[0];
            int[] ints = (int[]) saved[1];
            this.targetStart = ints[0];
            this.targetLength = ints[1];
            this.pathLength = ints[2];
            this.canonicalLength = ints[3];
            this.canonicalChecked = ints[4] != 0;
            this.canonicalTarget = (byte[]) saved[2];
        }

        /// The headers as a Map, lower-cased names to values.
        ///
        /// Built on the first call and cached. Prefer [#getHeader]: this
        /// allocates a String per name and per value, which is the cost the slice
        /// representation exists to avoid.
        public Map getHeaders() {
            if (headers == null) {
                Map out = new LinkedHashMap();
                for (int iter = 0 ; iter < headerCount ; iter++) {
                    int base = iter * 4;
                    String name = lowerCaseString(raw, slices[base], slices[base + 1]);
                    String value = asciiString(raw, slices[base + 2], slices[base + 3]);
                    Object existing = out.get(name);
                    if (existing == null) {
                        out.put(name, value);
                    } else {
                        // Combined in arrival order, as the HTTP/2 path does. Replacing
                        // meant getHeader() answered with the FIRST occurrence while
                        // this map held the last, so a cookie split across two fields
                        // was visible through one API and gone from the other -- and a
                        // generated dispatcher reads this map.
                        out.put(name, String.valueOf(existing)
                                + ("cookie".equals(name) ? "; " : ",") + value);
                    }
                }
                headers = out;
            }
            return headers;
        }

        /// One header by name, matched case-insensitively. Allocates only the value.
        public String getHeader(String name) {
            if (name == null) {
                return null;
            }
            if (raw == null) {
                Object v = headers.get(asciiLower(name));
                return v == null ? null : String.valueOf(v);
            }
            int at = indexOfHeader(name);
            if (at < 0) {
                return null;
            }
            if (countHeader(name) == 1) {
                return asciiString(raw, slices[at + 2], slices[at + 3]);
            }
            // Repeated field. getHeaders() combines these and the HTTP/2 path does
            // too; returning only the first meant a handler reading getHeader saw
            // less than one reading getHeaders, and cookies split across two Cookie
            // fields -- which is legal on the wire -- simply vanished from the
            // second one. Authentication that reads a cookie could then differ by
            // which API it used, or by protocol.
            //
            // Cookie joins with "; " because that is its own delimiter (RFC 6265);
            // everything else with "," as RFC 9110 5.3 defines for a list field.
            String separator = "cookie".equalsIgnoreCase(name) ? "; " : ", ";
            StringBuilder joined = new StringBuilder();
            for (int iter = 0 ; iter < headerCount ; iter++) {
                int base = iter * 4;
                if (!sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], name)) {
                    continue;
                }
                if (joined.length() > 0) {
                    joined.append(separator);
                }
                joined.append(asciiString(raw, slices[base + 2], slices[base + 3]));
            }
            return joined.toString();
        }

        /// Lowercases an ASCII header name.
        ///
        /// NOT String.toLowerCase(), which is locale sensitive and has no overload
        /// here that takes a Locale: on a Turkish default the I of "COOKIE" folds to
        /// a dotless i and the lookup misses a header that is present. A field name
        /// is ASCII by specification, so it folds by hand. Six lines, copied rather
        /// than shared, as the other folds in this tree are.
        private static String asciiLower(String name) {
            int length = name.length();
            StringBuilder out = new StringBuilder(length);
            for (int iter = 0 ; iter < length ; iter++) {
                char c = name.charAt(iter);
                out.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
            }
            return out.toString();
        }

        /// The slice index of a header, or -1. No allocation on either path.
        int indexOfHeader(String name) {
            // Callers guard on raw != null; headerCount is 0 for the map form, so
            // this returns -1 there rather than reading a null slices array.
            //
            // The name is folded ONCE, not once per header. sliceEqualsIgnoreCase
            // reads it with charAt and case-folds it on every comparison, so a
            // four-header request folded the same needle four times over -- and the
            // generated code shows why that is not free: each character costs a
            // cn1InlStrCharAt (which re-checks the string's coder) plus a foldAscii
            // call, against a plain array read on the other side.
            byte[] needle = foldedBytes(name);
            if (needle == null) {
                // Not ASCII-foldable, so the general path is the only correct one.
                for (int iter = 0 ; iter < headerCount ; iter++) {
                    int base = iter * 4;
                    if (sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], name)) {
                        return base;
                    }
                }
                return -1;
            }
            for (int iter = 0 ; iter < headerCount ; iter++) {
                int base = iter * 4;
                if (sliceEqualsFolded(raw, slices[base], slices[base + 1], needle)) {
                    return base;
                }
            }
            return -1;
        }

        // Whether a header's value contains a token, case-insensitively. Used for
        // "connection: keep-alive" and friends without materialising the value.

        /// Whether a comma-separated field lists this token.
        ///
        /// A WHOLE token, not a substring. "Connection: disclose" contains "close"
        /// and "not-keep-alive" contains "keep-alive", and a substring test read
        /// both as the option itself -- so an extension token nobody here has heard
        /// of decided whether the connection stays open, which is a framing
        /// decision made on an unrelated name. Every occurrence of the field is
        /// searched, because a repeated one is as legal as a repeated Cookie.
        boolean headerContains(String name, String token) {
            if (raw == null) {
                Object v = headers == null ? null : headers.get(asciiLower(name));
                return v != null && listHasToken(String.valueOf(v), token);
            }
            for (int iter = 0 ; iter < headerCount ; iter++) {
                int base = iter * 4;
                if (!sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], name)) {
                    continue;
                }
                if (sliceHasToken(raw, slices[base + 2], slices[base + 3], token)) {
                    return true;
                }
            }
            return false;
        }

        /// The slice form: no String is built for the field or for its tokens.
        private boolean sliceHasToken(byte[] data, int start, int length, String token) {
            int end = start + length;
            int at = start;
            while (at < end) {
                while (at < end && (data[at] == ' ' || data[at] == '\t' || data[at] == ',')) {
                    at++;
                }
                int tokenStart = at;
                while (at < end && data[at] != ',') {
                    at++;
                }
                int tokenEnd = at;
                while (tokenEnd > tokenStart
                        && (data[tokenEnd - 1] == ' ' || data[tokenEnd - 1] == '\t')) {
                    tokenEnd--;
                }
                if (tokenEnd - tokenStart == token.length()
                        && sliceEqualsIgnoreCase(data, tokenStart, tokenEnd - tokenStart, token)) {
                    return true;
                }
            }
            return false;
        }

        /// The String form, for a Request built from a map rather than a socket.
        private boolean listHasToken(String value, String token) {
            int at = 0;
            while (at <= value.length()) {
                int comma = value.indexOf(',', at);
                int end = comma < 0 ? value.length() : comma;
                int start = at;
                while (start < end && (value.charAt(start) == ' ' || value.charAt(start) == '\t')) {
                    start++;
                }
                int trimmed = end;
                while (trimmed > start
                        && (value.charAt(trimmed - 1) == ' ' || value.charAt(trimmed - 1) == '\t')) {
                    trimmed--;
                }
                // regionMatches(true, ...) compares character by character and is
                // locale independent, unlike folding both sides with toLowerCase().
                if (trimmed - start == token.length()
                        && value.regionMatches(true, start, token, 0, token.length())) {
                    return true;
                }
                if (comma < 0) {
                    return false;
                }
                at = comma + 1;
            }
            return false;
        }

        /// How many headers arrived, so a duplicate can be detected.
        int countHeader(String name) {
            int found = 0;
            for (int iter = 0 ; iter < headerCount ; iter++) {
                int base = iter * 4;
                if (sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], name)) {
                    found++;
                }
            }
            return found;
        }

        /// The body as text, or null when the request has none.
        ///
        /// A text body -- any Content-Type that is not binary, or none -- was
        /// checked to be UTF-8 when it arrived, and a request whose body was not is
        /// answered 400 before any handler runs. A binary body (an upload, a
        /// `multipart/form-data` form) is meant for [#getBodyBytes]. Asked for as
        /// text anyway, it is decoded when its bytes are UTF-8 -- as Spring's string
        /// converter reads any media type into a `@RequestBody String` -- and throws
        /// when they are not, rather than handing a handler characters the client
        /// never sent.
        public String getBody() {
            if (body == null && bodySpool != null) {
                getBodyBytes();
            }
            if (body == null && bodyBytes != null) {
                if (bodyBytes != textBytes && !Utf8.isValid(bodyBytes, 0, bodyBytes.length)) { //NOPMD CompareObjectsWithEquals - textBytes is the same array once validated
                    throw new IllegalStateException("The request body is binary ("
                            + getHeader("Content-Type") + "); read it with getBodyBytes()");
                }
                try {
                    body = new String(bodyBytes, "UTF-8");
                } catch (java.io.UnsupportedEncodingException err) {
                    throw new IllegalStateException(err.toString(), err);
                }
            }
            return body;
        }

        /// Whether [#getBody] would answer rather than throw: true for a request
        /// with no body and for one whose bytes are UTF-8, without decoding them.
        /// A generated router asks this before it binds a body, and it then reads
        /// the bytes; asking by calling [#getBody] built a String of the whole body
        /// that nothing read, which for a 2.5KB JSON order was the largest single
        /// allocation of the request.
        public boolean isBodyText() {
            if (body != null) {
                return true;
            }
            if (bodyBytes == null && bodySpool != null) {
                getBodyBytes();
            }
            if (bodyBytes == null || bodyBytes == textBytes) { //NOPMD CompareObjectsWithEquals - the same array, already validated as text
                return true;
            }
            if (!Utf8.isValid(bodyBytes, 0, bodyBytes.length)) {
                return false;
            }
            textBytes = bodyBytes;
            return true;
        }

        /// The body as bytes, or null when the request has none: a binary body as
        /// it arrived -- decompressed when the client sent it gzip encoded -- and a
        /// text body as its UTF-8. The array is the request's; copy it to keep it
        /// beyond the handler.
        ///
        /// @throws IllegalStateException for a body larger than the in-memory
        /// limit (`CN1_HTTP_MAX_BODY_MB`), which only a spooled binary body can
        /// be; read that one with [#getBodyStream]
        public byte[] getBodyBytes() {
            byte[] bytes = bodyArray();
            // Handed to application code, which may keep it: a field, a queue, a
            // cache. The connection must then not copy its next body into it, so
            // it gives the array up and the next request allocates its own. Only
            // [#borrowBodyBytes], whose caller is generated and keeps nothing,
            // leaves the array with the connection.
            Conn owner = bodyOwner;
            if (bytes != null && owner != null && owner.bodyScratch == bytes) { //NOPMD CompareObjectsWithEquals - whether the connection still lends this very array
                owner.bodyScratch = null;
                owner.bodyScratchOwner = null;
            }
            return bytes;
        }

        /// [#getBodyBytes] for a generated router's JSON codec, which parses the
        /// array before the handler runs and passes on the object it built, never
        /// the array. That is the one reader whose array the connection may copy
        /// its next body into, so this is not for application code: an array read
        /// here is overwritten by the connection's next request. A handler uses
        /// [#getBodyBytes].
        public byte[] borrowBodyBytes() {
            return bodyArray();
        }

        /// The connection read another request into this one's body array: forget
        /// it, so a request object kept past its exchange answers no body rather
        /// than another request's.
        void bodyArrayTaken() {
            this.bodyBytes = null;
            this.textBytes = null;
        }

        private byte[] bodyArray() {
            if (bodyBytes != null) {
                return bodyBytes;
            }
            if (bodySpool != null) {
                if (bodySpool.length() > MAX_BODY_BYTES) {
                    throw new IllegalStateException("The request body is " + bodySpool.length()
                            + " bytes, past the in-memory limit; read it with getBodyStream()");
                }
                try {
                    bodyBytes = bodySpool.toBytes();
                } catch (IOException err) {
                    throw new IllegalStateException("could not read the spooled body: "
                            + err.getMessage(), err);
                }
                return bodyBytes;
            }
            if (body == null) {
                return null;
            }
            if (encodedBody == null) {
                encodedBody = Response.bytes(body);
            }
            return encodedBody;
        }

        /// The body as a stream, whatever its size: the way to read an upload that
        /// may be larger than the server keeps in memory. A binary body past
        /// `CN1_HTTP_SPOOL_THRESHOLD_KB` was written to an unlinked temporary file
        /// as it arrived, and this reads that file; a smaller one is read from
        /// memory. Each call starts from the beginning. Valid for the duration of
        /// the request -- the file is deleted once the exchange ends.
        public InputStream getBodyStream() {
            if (bodySpool != null) {
                return bodySpool.open();
            }
            byte[] bytes = getBodyBytes();
            return new java.io.ByteArrayInputStream(bytes == null ? EMPTY_BODY : bytes);
        }

        /// The body's length in bytes, 0 when there is none, without reading a
        /// spooled one into memory.
        public long getBodyLength() {
            if (bodySpool != null) {
                return bodySpool.length();
            }
            byte[] bytes = bodyArray();
            return bytes == null ? 0 : bytes.length;
        }

        /// The parts of a `multipart/form-data` body, in order; an empty list
        /// when the body is not one. Throws IllegalArgumentException for a body
        /// that says it is multipart and is not well formed, which a generated
        /// router answers with a 400.
        public List getParts() {
            if (parts == null) {
                String type = getHeader("Content-Type");
                String boundary = Multipart.boundary(type);
                if (boundary == null && Multipart.isMultipart(type)) {
                    // Declared multipart with no usable boundary: malformed, and
                    // refused as such. Read as "not multipart", a route whose
                    // @RequestPart values are optional ran on a body nothing parsed.
                    throw new IllegalArgumentException("the multipart/form-data body names no "
                            + "valid boundary");
                }
                if (boundary != null && bodySpool != null) {
                    // Parsed in place: each part is a slice of the spool file.
                    parts = Multipart.parse(bodySpool, boundary);
                    return parts;
                }
                byte[] data = boundary == null ? null : getBodyBytes();
                if (boundary != null && (data == null || data.length == 0)) {
                    // Even a form with no fields carries its closing delimiter, so
                    // a multipart body with no bytes at all is malformed -- not a
                    // request with no parts for an optional binding to run on.
                    throw new IllegalArgumentException("the multipart/form-data body is empty");
                }
                parts = data == null ? new ArrayList() : Multipart.parse(data, boundary);
            }
            return parts;
        }

        /// The first part named `name`, or null.
        public Part getPart(String name) {
            for (Object each : getParts()) {
                Part p = (Part) each;
                if (name != null && name.equals(p.getName())) {
                    return p;
                }
            }
            return null;
        }

        /// A request parameter, as `@RequestParam` reads it and as a servlet
        /// container does: the query string first, then the fields of a form body
        /// -- `application/x-www-form-urlencoded`, the parts of a
        /// `multipart/form-data` one that are not files, or the `name=value`
        /// lines of a `text/plain` one. Null when neither has it.
        ///
        /// @throws IllegalArgumentException when the body says it is multipart and
        /// is not well formed, as [#getParts] does; read as "no such field", a
        /// route whose parameters are all optional ran on a body nothing parsed
        /// @throws IllegalStateException when the field is a multipart part that is
        /// not UTF-8 text. A generated `@RequestParam` binding answers either with 400
        /// Every value of a request parameter, as `@RequestParam List<String>`
        /// binds it and `getParameterValues` answers in a servlet container: the
        /// query string's values, then the form body's.
        ///
        /// @throws IllegalArgumentException and IllegalStateException as [#param]
        public List<String> params(String name) {
            List<String> out = queryParams(name);
            if (name == null) {
                return out;
            }
            String type = getHeader("Content-Type");
            if (Multipart.isForm(type)) {
                out.addAll(Multipart.formValues(getBody(), name));
            } else if (Multipart.isTextPlain(type)) {
                out.addAll(Multipart.textPlainValues(getBody(), name));
            } else if (Multipart.isMultipart(type)) {
                for (Object each : getParts()) {
                    Part p = (Part) each;
                    if (name.equals(p.getName()) && p.getFilename() == null) {
                        out.add(p.getText());
                    }
                }
            }
            return out;
        }

        public String param(String name) {
            String query = queryParam(name);
            if (query != null || name == null) {
                return query;
            }
            String type = getHeader("Content-Type");
            if (Multipart.isForm(type)) {
                return Multipart.formValue(getBody(), name);
            }
            if (Multipart.isTextPlain(type)) {
                List<String> values = Multipart.textPlainValues(getBody(), name);
                return values.isEmpty() ? null : values.get(0);
            }
            if (Multipart.isMultipart(type)) {
                Part p = getPart(name);
                return p == null || p.getFilename() != null ? null : p.getText();
            }
            return null;
        }
    }

    /// One part of a `multipart/form-data` request body: a form field, or an
    /// uploaded file when it has a filename.
    public static final class Part {
        private final String name;
        private final String filename;
        private final String contentType;
        private final Map headers;
        /// The content in memory; null for a part of a spooled body until
        /// [#getBytes] reads it.
        private byte[] data;
        /// The spooled body this part is a slice of, or null.
        private final Spool source;
        private final long offset;
        private final long length;

        Part(String name, String filename, String contentType, Map headers, byte[] data) {
            this.name = name;
            this.filename = filename;
            this.contentType = contentType;
            this.headers = headers;
            this.data = data;
            this.source = null;
            this.offset = 0;
            this.length = data.length;
        }

        /// A part of a body spooled to disk, read in place rather than copied.
        Part(String name, String filename, String contentType, Map headers, Spool source,
                long offset, long length) {
            this.name = name;
            this.filename = filename;
            this.contentType = contentType;
            this.headers = headers;
            this.source = source;
            this.offset = offset;
            this.length = length;
        }

        /// The field name from its Content-Disposition, or null.
        public String getName() {
            return name;
        }

        /// The uploaded file's name as the client gave it, or null for a plain
        /// field. Never use it as a path: it is whatever the client sent.
        public String getFilename() {
            return filename;
        }

        /// The part's Content-Type, or null when it declared none.
        public String getContentType() {
            return contentType;
        }

        /// One of the part's own headers, by a name in any case; or null.
        public String getHeader(String headerName) {
            if (headerName == null) {
                return null;
            }
            java.util.Iterator it = headers.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                if (headerName.equalsIgnoreCase((String) e.getKey())) {
                    return (String) e.getValue();
                }
            }
            return null;
        }

        /// The part's content length in bytes, capped at [Integer#MAX_VALUE]; see
        /// [#getLength] for a part that may be larger.
        public int getSize() {
            return length > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) length;
        }

        /// The part's content length in bytes.
        public long getLength() {
            return length;
        }

        /// The part's content as a stream, which is how to read a large upload: a
        /// part of a body that was spooled to disk is read from the spool file,
        /// never brought into memory whole. The stream is valid for the duration
        /// of the request; the file is gone once the response has been sent.
        public InputStream getInputStream() {
            if (data != null) {
                return new java.io.ByteArrayInputStream(data);
            }
            return source.open(offset, length);
        }

        /// The part's content. The array is the part's; copy it to change it.
        ///
        /// @throws IllegalStateException for a part larger than the server's
        /// in-memory body limit (`CN1_HTTP_MAX_BODY_MB`), which only a spooled
        /// body can hold; read that one with [#getInputStream]
        public byte[] getBytes() {
            if (data == null) {
                if (length > MAX_BODY_BYTES) {
                    throw new IllegalStateException("Part \"" + name + "\" is " + length
                            + " bytes, past the in-memory limit; read it with getInputStream()");
                }
                try {
                    data = source.toBytes(offset, (int) length);
                } catch (IOException err) {
                    throw new IllegalStateException("could not read part \"" + name + "\": "
                            + err.getMessage(), err);
                }
            }
            return data;
        }

        /// The part's content as UTF-8 text. Throws IllegalStateException when it
        /// is not valid UTF-8 -- a binary upload -- rather than returning
        /// replacement characters the client never sent.
        public String getText() {
            byte[] bytes = getBytes();
            if (!Utf8.isValid(bytes, 0, bytes.length)) {
                throw new IllegalStateException("Part \"" + name + "\" is not UTF-8 text");
            }
            try {
                return new String(bytes, "UTF-8");
            } catch (java.io.UnsupportedEncodingException err) {
                throw new IllegalStateException(err.toString(), err);
            }
        }
    }

    /// Generates a response on the serving worker, with bounded transport buffering.
    /// Open sources inside writeTo and close them with try-with-resources. The server
    /// invokes this only for responses that carry a body, never for HEAD or a bodiless
    /// status. Capture request values in the handler; do not retain the Request or output.
    /// A disconnect, reset or socket timeout makes writes throw IOException; let it
    /// propagate so generation stops and source cleanup runs. No temporary files or
    /// producer threads are created. Closing output flushes it, but not the connection.
    ///
    /// A writer that holds something open until it runs -- an upstream
    /// connection, a file -- should also implement `java.io.Closeable`. The
    /// server does not always call [#writeTo(OutputStream)]: a HEAD request, a
    /// status that carries no body, an HTTP/2 stream it cannot open, or a client
    /// gone before the headers were written all skip it. In each of those it
    /// calls `close()` instead, so the writer's resource is released either way.
    public interface BodyWriter {
        void writeTo(OutputStream output) throws IOException;
    }

    /// What a handler returns.
    public static final class Response {
        // Not final because Request.respond hands back ONE Response per connection,
        // re-pointed per request. The same trade the Request beside it already
        // makes: valid for the duration of Handler.handle and not beyond it, which
        // is the whole window in which a handler can see it. A handler that would
        // rather own its Response still writes new Response(...) and pays for it.
        int status;
        String contentType;
        byte[] body;
        /// When >= 0 the body is this descriptor, and the server owns closing it.
        int fileFd;
        long fileOffset;
        long fileLength;
        Map extraHeaders;
        /// Set by [Request#frameworkError]: an answer the generated router made
        /// itself (a body it could not decode, a content type the route does not
        /// consume), which the application's error route may replace. Cleared on
        /// reuse, so a handler's own 400 on the same connection stands.
        boolean frameworkError;
        /// Serialised into the connection buffer at write time; see jsonValue.
        Object deferredJson;
        boolean hasDeferredJson;
        /// How deferredJson is written, or null for [Json#write(Object, ByteSink)].
        Json.Encoder deferredEncoder;

        /// Writes the deferred value into `out`, through its encoder when it has one.
        void writeDeferredJson(ByteSink out) {
            // The application's code, and as long as its value is: a turn may end in it as
            // it may in the handler.
            boolean before = VirtualThread.isSliced();
            VirtualThread.sliced(true);
            try {
                if (deferredEncoder != null) {
                    deferredEncoder.write(deferredJson, out);
                } else {
                    Json.write(deferredJson, out);
                }
            } finally {
                VirtualThread.sliced(before);
            }
        }

        /// The deferred value as its own array, for the paths with no connection
        /// buffer to render into (HTTP/2 frames, serialising before a copy).
        byte[] deferredJsonBytes() {
            ByteSink sink = new ByteSink(256);
            writeDeferredJson(sink);
            byte[] out = new byte[sink.length()];
            System.arraycopy(sink.bytes(), 0, out, 0, out.length);
            return out;
        }
        BodyWriter bodyWriter;
        /// The length a HEAD answer advertises for a bodiless response, or -1 to
        /// measure the body as usual: HttpProxy's HEAD carries the upstream's
        /// figure for a representation it never fetched. Content-Length belongs
        /// to the server (isServerOwnedHeader), so this is how it is passed.
        long describedLength = -1;

        /// Drops what this response pointed at, once it has been written.
        ///
        /// Pooled per connection like the Request, so between responses it goes on
        /// referencing the last one -- and deferredJson is a handler's object
        /// graph, which for a large result is the largest thing either side holds.
        /// reset() assigns every field below before anything reads it.
        void releaseRetained() {
            this.deferredJson = null;
            this.hasDeferredJson = false;
            this.deferredEncoder = null;
            this.bodyWriter = null;
            this.describedLength = -1;
            this.body = EMPTY_BODY;
            this.extraHeaders = null;
        }

        /// Closes the file this response would have sent, for one that will never
        /// be written: the writer is what normally closes it, and a response
        /// replaced by a 500 never reaches the writer.
        void discard() {
            if (fileFd >= 0) {
                StaticFiles.closeFile(fileFd);
                fileFd = -1;
            }
            releaseWriter();
        }

        /// Closes a Closeable writer that will never run, and forgets it.
        void releaseWriter() {
            BodyWriter writer = bodyWriter;
            bodyWriter = null;
            if (writer instanceof java.io.Closeable) {
                try {
                    ((java.io.Closeable) writer).close();
                } catch (IOException ignored) {
                    // Releasing what a response that is never sent held; there is
                    // nobody left to report a failure to.
                }
            }
        }

        /// Serialises a deferred JSON body now, into an ordinary one, so the
        /// object graph may change after this without changing the response.
        void serializeDeferredJson() {
            if (hasDeferredJson) {
                body = deferredJsonBytes();
                deferredJson = null;
                hasDeferredJson = false;
                deferredEncoder = null;
            }
        }

        /// Re-points this Response. Every field is assigned with no "unchanged"
        /// case: a field left behind describes the PREVIOUS response on this
        /// connection, and deferredJson is the one that would hurt -- it makes the
        /// writer serialise an object the handler never returned.
        void reset(int status, String contentType, byte[] body, int fileFd,
                   long fileOffset, long fileLength, Map extraHeaders) {
            this.status = status;
            this.contentType = contentType;
            this.body = body == null ? EMPTY_BODY : body;
            this.fileFd = fileFd;
            this.fileOffset = fileOffset;
            this.fileLength = fileLength;
            this.extraHeaders = extraHeaders;
            this.frameworkError = false;
            this.deferredJson = null;
            this.hasDeferredJson = false;
            this.deferredEncoder = null;
            this.bodyWriter = null;
            this.describedLength = -1;
        }

        public Response(int status, String contentType, byte[] body) {
            this(status, contentType, body == null ? new byte[0] : body, -1, 0, 0, null);
        }

        /// A body AND application headers, which nothing public could express.
        ///
        /// The constructor above always passed null for them, empty() takes headers
        /// but discards the body, and file() wants a descriptor -- so a handler
        /// returning JSON with a Set-Cookie, a CORS header or a cache directive had
        /// no supported way to say so, even though both protocol writers send extra
        /// headers. Server-owned names are still refused at write time.
        public Response(int status, String contentType, byte[] body, Map extraHeaders) {
            this(status, contentType, body == null ? new byte[0] : body, -1, 0, 0,
                    extraHeaders);
        }

        Response(int status, String contentType, byte[] body,
                 int fileFd, long fileOffset, long fileLength, Map extraHeaders) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
            this.fileFd = fileFd;
            this.fileOffset = fileOffset;
            this.fileLength = fileLength;
            this.extraHeaders = extraHeaders;
        }

        /// This response with other extra headers, as a NEW object. For a header
        /// the server adds to one request's answer -- a session cookie -- because
        /// the Response a handler returns may be a constant shared by every
        /// request, and writing into it would hand one client's cookie to the next.
        /// Only one of the two is ever sent, so a file descriptor it carries still
        /// has exactly one owner.
        /// The route template that answered, such as `/api/v2/apps/{id}`, on a
        /// response from [com.codename1.backend.Backend#dispatch(Request,
        /// com.codename1.backend.security.Authentication)]; null for any other
        /// response, and when no route matched.
        String matchedRoute;

        /// The template of the route that answered an in-process dispatch as a
        /// user, or null; see the field.
        ///
        /// @return the route template, or null
        public String getMatchedRoute() {
            return matchedRoute;
        }

        Response withHeaders(Map headers) {
            Response copy = new Response(status, contentType, body, fileFd, fileOffset,
                    fileLength, headers);
            copy.deferredJson = deferredJson;
            copy.hasDeferredJson = hasDeferredJson;
            copy.deferredEncoder = deferredEncoder;
            copy.bodyWriter = bodyWriter;
            copy.describedLength = describedLength;
            return copy;
        }

        /// A response generated as it is downloaded. Its length is unknown: HTTP/1.1
        /// uses chunked framing, HTTP/1.0 closes after the body, and HTTP/2 uses DATA
        /// frames with flow control. A generation failure aborts the response; headers
        /// have already been sent, so it cannot be replaced with a successful error body.
        public static Response stream(int status, String contentType, BodyWriter writer) {
            if (writer == null) {
                throw new NullPointerException("writer");
            }
            Response response = new Response(status, contentType, EMPTY_BODY);
            response.bodyWriter = writer;
            return response;
        }

        /// A response whose body is a file. The server sends it with sendfile where
        /// the platform has it, so the bytes never enter user space, and CLOSES the
        /// descriptor when it is done -- a handler that returned one must not.
        public static Response file(int status, String contentType, int fd,
                                    long offset, long length, Map extraHeaders) {
            return new Response(status, contentType, null, fd, offset, length, extraHeaders);
        }

        public static Response text(int status, String body) {
            return new Response(status, "text/plain; charset=utf-8", bytes(body));
        }

        public static Response json(int status, String body) {
            return new Response(status, "application/json; charset=utf-8", bytes(body));
        }

        /// A JSON response serialised straight into the connection's write buffer.
        ///
        /// Prefer this to json(status, Json.write(value)): that builds a
        /// StringBuilder, grows its char\[\], copies it into a String and encodes
        /// that to bytes, for a document about to go to a socket and be discarded.
        /// Deliberately a DIFFERENT NAME rather than an overload taking Object --
        /// an overload would bind a String-typed variable to this method and
        /// double-encode it, which is exactly the kind of thing that is found in
        /// production rather than in review.
        public static Response jsonValue(int status, Object value) {
            Response r = new Response(status, "application/json; charset=utf-8",
                    EMPTY_BODY, -1, 0, 0, null);
            r.deferredJson = value;
            r.hasDeferredJson = true;
            return r;
        }

        /// A response with headers but no body, for 304 and for HEAD.
        public static Response empty(int status, String contentType, Map extraHeaders) {
            return new Response(status, contentType, new byte[0], -1, 0, 0, extraHeaders);
        }

        public int getStatus() {
            return status;
        }

        /// The content type, or null.
        public String getContentType() {
            return contentType;
        }

        /// The body as it will be sent, for a unit test that called a handler
        /// directly; a deferred JSON value is written now. A file or streamed body
        /// is not held in memory -- read those through `MockMvc`, which sends the
        /// request the way a listener does.
        public byte[] getBody() {
            if (fileFd >= 0 || bodyWriter != null) {
                throw new IllegalStateException("A file or streamed body is not held in memory");
            }
            serializeDeferredJson();
            return body == null ? new byte[0] : body;
        }

        /// Adds a response header and returns this Response. A copy is made
        /// rather than writing into the map the Response was built with, which
        /// may be a caller's constant; a header the server owns -- Date,
        /// Content-Length -- is refused when the response is written.
        public Response header(String name, String value) {
            Map copy = new LinkedHashMap();
            if (extraHeaders != null) {
                copy.putAll(extraHeaders);
            }
            copy.put(name, value);
            extraHeaders = copy;
            return this;
        }

        /// Adds a value to the header, keeping any already set under that exact
        /// name, as the Servlet API's `addHeader` does: each value goes out on its
        /// own line (`Set-Cookie`, `Vary`). [#header] replaces instead.
        public Response addHeader(String name, String value) {
            Map copy = new LinkedHashMap();
            if (extraHeaders != null) {
                copy.putAll(extraHeaders);
            }
            Object old = copy.get(name);
            if (old == null) {
                copy.put(name, value);
            } else {
                List values = new ArrayList();
                if (old instanceof List) {
                    values.addAll((List) old);
                } else {
                    values.add(old);
                }
                values.add(value);
                copy.put(name, values);
            }
            extraHeaders = copy;
            return this;
        }

        /// Whether a header of this name, in any case, has been set.
        boolean hasHeader(String name) {
            return headerValue(name) != null;
        }

        /// The value set for a header of this name, in any case, or null.
        String headerValue(String name) {
            if (extraHeaders == null) {
                return null;
            }
            java.util.Iterator it = extraHeaders.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry e = (Map.Entry) it.next();
                if (name.equalsIgnoreCase(String.valueOf(e.getKey())) && e.getValue() != null) {
                    return String.valueOf(e.getValue());
                }
            }
            return null;
        }

        /// Adds `token` to a comma-separated header such as Vary, keeping what is
        /// there, and setting it under the name it already has. A value the
        /// handler gave as a List is joined element by element -- its toString()
        /// would send "[Origin, Cookie]", brackets a cache cannot read as field
        /// names -- and a token already listed is not added twice.
        void appendToken(String name, String token) {
            String key = name;
            StringBuilder existing = new StringBuilder();
            if (extraHeaders != null) {
                java.util.Iterator it = extraHeaders.entrySet().iterator();
                while (it.hasNext()) {
                    Map.Entry e = (Map.Entry) it.next();
                    if (name.equalsIgnoreCase(String.valueOf(e.getKey()))) {
                        key = String.valueOf(e.getKey());
                        Object value = e.getValue();
                        if (value instanceof List) {
                            for (Object item : (List) value) {
                                joinToken(existing, item);
                            }
                        } else {
                            joinToken(existing, value);
                        }
                    }
                }
            }
            String current = existing.toString();
            int start = 0;
            while (start <= current.length()) {
                int comma = current.indexOf(',', start);
                int end = comma < 0 ? current.length() : comma;
                if (current.substring(start, end).trim().equalsIgnoreCase(token)) {
                    header(key, current);
                    return;
                }
                if (comma < 0) {
                    break;
                }
                start = comma + 1;
            }
            joinToken(existing, token);
            header(key, existing.toString());
        }

        private static void joinToken(StringBuilder out, Object value) {
            String text = value == null ? "" : String.valueOf(value).trim();
            if (text.length() == 0) {
                return;
            }
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(text);
        }

        private static byte[] bytes(String s) {
            try {
                return s == null ? new byte[0] : s.getBytes("UTF-8");
            } catch (IOException err) {
                return new byte[0];
            }
        }
    }

    public interface Handler {
        Response handle(Request request) throws Exception;
    }

    /// A handler that also shapes the answers this server writes on its own: the
    /// 404 for a request no handler took and the 500 for one that threw. The
    /// backend's CORS policy goes on those too, or a browser reports the real
    /// status as a CORS failure. Package-private: only Backend's chain is one.
    interface FallbackDecorator {
        void decorateFallback(Request request, Response response);
    }

    /// A handler that is also asked before a WebSocket upgrade is routed, for an
    /// exact route and a fallback router alike. The upgrade does not pass through
    /// [Handler#handle], so without this a handshake reached its endpoint having
    /// met none of what guards the HTTP routes beside it. Package-private: only
    /// Backend's chain is one.
    interface UpgradeGuard {
        /// Null or a 101 response to let the handshake reach its endpoint; a 101
        /// carries security and session headers. Otherwise the answer it is
        /// refused with: a whole response -- its status, and the headers that
        /// tell the client what to do about it, a `WWW-Authenticate` challenge
        /// above all. The server writes it as the HTTP response it is and
        /// closes the connection; the response is the caller's to write into.
        Response checkUpgrade(Request request);
    }

    /// A handler that knows whose word is taken for where a request came from;
    /// see [ForwardedHeaders]. Asked once, when the server is made, so every
    /// request -- a WebSocket handshake included -- carries the answer from the
    /// first one on. Package-private: only Backend's chain is one.
    interface Forwarding {
        /// The policy, or null when the forwarding headers are not read.
        ForwardedHeaders forwardedHeaders();
    }

    /// A handler that knows, from a request's head alone, the most body the
    /// route it is for accepts -- `@RequestBodyLimit` -- so the server refuses
    /// a larger one before reading it. Package-private: only Backend's chain.
    interface BodyLimits {
        /// The route's limit in bytes, or -1 for the server's own.
        long bodyLimit(Request head);
    }

    /// The most body `head`'s route accepts, or `cap` when that is the smaller
    /// or the route sets none.
    private long bodyCap(Request head, long cap) {
        long route = head.bodyLimit;
        return route >= 0 && route < cap ? route : cap;
    }

    /// The chain a request is being served by, for [Request#forward].
    /// Package-private: only Backend's chain is one.
    interface Dispatching {
        /// The chain's answer for `request` re-pointed at `path`, or null.
        Response forward(Request request, String path) throws Exception;
    }

    /// The status-only answer for `request`, decorated by the handler when it asks.
    private Response fallback(Request request, int status, String text) {
        Response response = Response.text(status, text);
        if (handler instanceof FallbackDecorator) {
            try {
                ((FallbackDecorator) handler).decorateFallback(request, response);
            } catch (RuntimeException err) {
                // The bare answer still goes out; a decorator never costs the reply.
                System.err.println("fallback decoration failed: " + err);
            }
        }
        return response;
    }

    /// Chooses the websocket endpoint for an upgrade request, or null when this
    /// router does not serve that path.
    ///
    /// The same "null means not mine" the Handler chain uses, so a generated router
    /// can answer for the routes it knows and leave the rest alone.
    ///
    /// A router that wants a refusal other than 404 returns [#refuseUpgrade]
    /// instead of null: the handshake is then answered with that response.
    public interface WebSocketHandler {
        WebSocket open(Request request) throws Exception;
    }

    /// An endpoint a [WebSocketHandler] returns to refuse the upgrade with
    /// `status` and `body` rather than the 404 a null answers -- a 403 for a
    /// client that is not allowed in, a 400 for a handshake missing what the
    /// endpoint needs. The status must be 400 or higher; anything else is
    /// answered as a 500, because a refusal that reads as a success would leave
    /// the client waiting for a session that never starts. The body is sent as
    /// `text/plain` and may be null.
    public static WebSocket refuseUpgrade(int status, String body) {
        return new UpgradeRefusal(Response.text(status, body == null ? "" : body));
    }

    /// [#refuseUpgrade(int, String)] with a whole response, so the refusal can
    /// carry its own headers and content type.
    public static WebSocket refuseUpgrade(Response response) {
        if (response == null) {
            throw new IllegalArgumentException("a refusal needs a response");
        }
        return new UpgradeRefusal(response);
    }

    /// The marker [#refuseUpgrade] answers. It is never opened: the server sees
    /// it before the handshake and writes its response instead.
    static final class UpgradeRefusal implements WebSocket {
        final Response response;

        UpgradeRefusal(Response response) {
            this.response = response;
        }

        @Override
        public void onOpen(WebSocketSession session) {
        }

        @Override
        public void onText(WebSocketSession session, String message) {
        }

        @Override
        public void onBinary(WebSocketSession session, byte[] message, int offset,
                             int length) {
        }
    }

    /// Where websocket routes come from.
    ///
    /// The server ASKS for them, once, while it is starting and before the listener
    /// accepts anything. It is not a setter, and that is the point: this server is
    /// event driven everywhere else -- a Handler is called, a `@RestController` is
    /// found by the build, `Backend.Handlers` is invoked with what the server
    /// opened -- and a mutable registry an application pokes at afterwards is a
    /// different model bolted onto the side of it.
    ///
    /// It also removes a race rather than documenting one. Registration that
    /// happened after `start` returned left a window in which the listener was
    /// already bound and a valid upgrade arriving in it fell through to the
    /// ordinary HTTP handler, because the route it wanted did not exist yet.
    /// A callback the server runs before it accepts cannot have that window.
    public interface WebSocketRoutes {
        void register(WebSocketRegistry registry) throws Exception;
    }

    /// What a [WebSocketRoutes] callback puts its endpoints into.
    public interface WebSocketRegistry {
        /// Serves `path` with `endpoint`.
        ///
        /// The path is matched against the request's CANONICAL path -- percent
        /// escapes decoded, query removed -- exactly as an HTTP route is, so a key
        /// that could never be selected is refused here rather than accepted and
        /// left unreachable.
        void route(String path, WebSocket endpoint);

        /// Serves `path` with `endpoint`, refusing with 1009 any message larger
        /// than `maxMessageBytes` -- Spring's per-container text and binary
        /// buffer size (8192 by default there). The server-wide cap still
        /// applies when it is the smaller.
        ///
        /// @param maxMessageBytes the largest message, at least 1
        void route(String path, WebSocket endpoint, long maxMessageBytes);

        /// Consulted for any upgrade [#route] did not claim.
        void fallback(WebSocketHandler router);
    }

    /// The registry handed to a WebSocketRoutes callback during start.
    private final class Registry implements WebSocketRegistry {
        @Override
        public void route(String path, WebSocket endpoint) {
            if (path == null || endpoint == null) {
                throw new IllegalArgumentException(
                        "a websocket route needs both a path and an endpoint");
            }
            // Refused rather than registered-and-unreachable. Routing matches the
            // canonical path without its query, so either of these is a key no
            // request could ever select -- and a server that starts happily with
            // an endpoint nothing can reach is worse than one that will not start.
            if (path.indexOf('%') >= 0) {
                throw new IllegalArgumentException("a websocket path is matched after "
                        + "percent-decoding, so register the decoded form, not: " + path);
            }
            if (path.indexOf('?') >= 0) {
                throw new IllegalArgumentException("a websocket path is matched without "
                        + "its query string, so register the path alone, not: " + path);
            }
            webSocketRoutes.put(path, endpoint);
            webSocketLimits.remove(path);
        }

        @Override
        public void route(String path, WebSocket endpoint, long maxMessageBytes) {
            if (maxMessageBytes < 1) {
                throw new IllegalArgumentException("a websocket message limit must be at least "
                        + "1 byte, not " + maxMessageBytes);
            }
            route(path, endpoint);
            webSocketLimits.put(path, Long.valueOf(maxMessageBytes));
        }

        @Override
        public void fallback(WebSocketHandler router) {
            webSocketRouter = router;
        }
    }

    /// How long stop() waits, after closing the sockets, for workers to unwind before
    /// it releases any session they might still have been inside.
    private static final int SESSION_RELEASE_GRACE_MILLIS = 2000;

    private static final int MAX_HEADER_BYTES = 64 * 1024;

    /// The largest websocket message this server will reassemble, before it answers
    /// 1009 and closes.
    ///
    /// A cap is not optional: a message is reassembled across as many frames as the
    /// peer likes, so without one a single client declares a length and the server
    /// grows a buffer to match. 8MB is generous for a control protocol and small
    /// enough that a few hundred connections cannot exhaust the machine between
    /// them.
    static final long MAX_WS_MESSAGE_BYTES =
            (long) envIntAtLeast("CN1_WS_MAX_MESSAGE_MB", 8, 1) * 1024L * 1024L;

    /// How long a websocket may be idle before it is shed, or 0 for never.
    ///
    /// Distinct from CN1_HTTP_TIMEOUT_MS, which is about a client that started a
    /// request and stopped. A websocket is idle by design, so this defaults to five
    /// minutes rather than fifteen seconds, and an application serving long-lived
    /// connections with no traffic sets it to 0.
    private static final int WS_IDLE_TIMEOUT_MILLIS =
            envInt("CN1_WS_IDLE_TIMEOUT_MS", 300000);

    /// Websocket reassembly memory held across the whole process.
    ///
    /// MAX_WS_MESSAGE_BYTES bounds one message on one session, and a peer may open
    /// as many sessions as MAX_CONNECTIONS allows -- so the per-message cap
    /// multiplies. This is the ceiling on the product, the same shape as the HTTP
    /// upload accounting, and for the same reason: a budget checked after the
    /// allocation bounds nothing.
    private static final long MAX_WS_INFLIGHT_BYTES =
            (long) envIntAtLeast("CN1_WS_MAX_INFLIGHT_MB", 64, 1) * 1024L * 1024L;

    private final java.util.concurrent.atomic.AtomicLong webSocketBytes =
            new java.util.concurrent.atomic.AtomicLong();

    /// Charges `extra` bytes against the process-wide budget, or refuses.
    ///
    /// A compare-and-set loop rather than addAndGet-then-check: the latter can
    /// overshoot the ceiling by however many sessions raced, and with an 8MB
    /// per-message cap the overshoot is the thing being bounded.
    boolean reserveWebSocketMemory(long extra) {
        if (extra <= 0) {
            return true;
        }
        while (true) {
            long held = webSocketBytes.get();
            long wanted = held + extra;
            if (wanted > MAX_WS_INFLIGHT_BYTES) {
                return false;
            }
            if (webSocketBytes.compareAndSet(held, wanted)) {
                return true;
            }
        }
    }

    void releaseWebSocketMemory(long amount) {
        if (amount > 0) {
            webSocketBytes.addAndGet(-amount);
        }
    }

    private volatile WebSocketHandler webSocketRouter; //NOPMD AvoidUsingVolatile - set from the start thread, read by every worker
    /// Cleared at the top of stop(), before the open sessions are snapshotted.
    ///
    /// An upgrade that completes after that snapshot is one the shutdown will
    /// never say goodbye to, so it is refused instead -- with a 503, which is what
    /// a client reaching a draining server should see.
    private volatile boolean acceptingUpgrades = true; //NOPMD AvoidUsingVolatile - cleared by stop(), read by the workers upgrading

    // How much response body one HTTP/2 turn may hold before it drains.
    //
    // Not a limit on any response, which MAX_BODY_BYTES governs: a limit on how
    // many of them may sit copied into native buffers at once while this loop
    // keeps answering the next ready stream.

    /// What a request body buffer starts at, and doubles from as bytes arrive. Not
    /// the declared Content-Length: see fillTo for why believing that number before
    /// the body exists is what lets a client allocate memory it never has to send.
    private static final int BODY_CHUNK_BYTES = 16 * 1024;

    /// Request-body bytes held by uploads IN PROGRESS, across the process.
    ///
    /// Growing with the data removed the case where a client allocates 8MB by
    /// declaring it and sending nothing. It does not bound the case where the
    /// client really sends nearly all of it on many connections and pauses before
    /// the last byte: that memory is real, it is held until the rate allowance
    /// expires, and nothing counted it. The connection ceiling is in the
    /// thousands, so a modest number of near-complete uploads is the machine.
    ///
    /// Scoped to the read, which is what makes it safe to account at all: the
    /// charge is taken as the buffer grows and given back in a finally on every
    /// path out of fillTo. A reservation that outlived the call would have to be
    /// threaded through borrowed thread buffers, owned copies and every failure
    /// path, and ONE leaked reservation wedges the server for good -- a worse
    /// failure than the one it fixes. What this bounds is uploads in flight,
    /// which is the shape of the attack.
    private static final java.util.concurrent.atomic.AtomicLong http1UploadBytes =
            new java.util.concurrent.atomic.AtomicLong();

    private static final long MAX_HTTP1_UPLOAD_BYTES =
            envInt("CN1_HTTP_MAX_UPLOAD_MB", 64) * 1024L * 1024L;

    /// Spool-file bytes held by pool-mode uploads still arriving, across all of
    /// them. Parked between packets they hold no worker, so the worker count no
    /// longer bounds how many can sit on disk at once; this does, and one past
    /// it is refused with 503 rather than filling the volume other requests and
    /// services share.
    private static final java.util.concurrent.atomic.AtomicLong http1UploadDiskBytes =
            new java.util.concurrent.atomic.AtomicLong();

    private static final long MAX_HTTP1_UPLOAD_DISK_BYTES =
            envInt("CN1_HTTP_MAX_UPLOAD_DISK_MB", 1024) * 1024L * 1024L;

    private static final long MAX_QUEUED_H2_BODY_BYTES = 4L * 1024 * 1024;

    /// File-backed HTTP/2 responses that may be outstanding across the process.
    /// A separate limit from the byte one because it is a separate resource: such
    /// a response holds a DESCRIPTOR and no heap, so the byte figure never sees
    /// it, and a peer that keeps its flow-control window shut holds one per
    /// stream for as long as it likes. Descriptors run out process-wide, and when
    /// they do the server stops accepting sockets and opening files entirely --
    /// a failure with nothing to do with whoever caused it.
    private static final int MAX_OPEN_H2_FILES = envInt("CN1_HTTP_MAX_H2_FILES", 128);

    /// Response-body heap that may be outstanding across the PROCESS. The limit
    /// beside it is per turn and per session, which bounds one connection -- and
    /// the connection ceiling is in the thousands, so a body per connection is
    /// still gigabytes. Memory runs out process-wide, so it is counted that way,
    /// exactly like the descriptors above.
    private static final long MAX_OPEN_H2_BODY_BYTES =
            envInt("CN1_HTTP_MAX_H2_BODY_MB", 64) * 1024L * 1024L;
    private static final int MAX_BODY_BYTES = 8 * 1024 * 1024;

    /// The largest BINARY, identity-encoded request body taken -- an upload, a
    /// `multipart/form-data` form -- on either protocol. Such a body past
    /// [#SPOOL_THRESHOLD] is written to an unlinked temporary file as it
    /// arrives and read through Request.getBodyStream, so this bounds disk, not
    /// heap. Text bodies (JSON, forms, XML) and compressed ones stay in memory
    /// and under MAX_BODY_BYTES, because a handler reads them whole anyway.
    /// The default is MAX_BODY_BYTES, so nothing changes until it is raised.
    /// Capped below 2 GiB: an HTTP/1 Content-Length is read as an int.
    static final long MAX_SPOOLED_BODY_BYTES = Math.min(Integer.MAX_VALUE,
            Math.max(MAX_BODY_BYTES, envInt("CN1_HTTP_MAX_SPOOLED_BODY_MB", 8) * 1024L * 1024L));

    /// The heap a spoolable body may take before it goes to disk.
    static final int SPOOL_THRESHOLD = Math.max(16 * 1024,
            Math.min(MAX_BODY_BYTES, envInt("CN1_HTTP_SPOOL_THRESHOLD_KB", 1024) * 1024));

    /// Pool mode: the most a streamed (BodyWriter) response is spooled before it
    /// is sent. Under it, the writer runs to the end without touching the socket
    /// and its output goes out as a plain body the client takes at its own pace
    /// (see StreamSink). Over it, the server stops spooling and writes straight
    /// to the client -- the one response that can then hold a worker, for a
    /// slow reader of a stream larger than this. Disk above SPOOL_THRESHOLD.
    // Not final only so a test can lower it; set at startup otherwise.
    static volatile long streamSpoolBytes = Math.max(1024L * 1024L, //NOPMD AvoidUsingVolatile - a test hook; read once per streamed response
            envInt("CN1_HTTP_STREAM_SPOOL_MB", 256) * 1024L * 1024L);

    /// Where spool files go; null for the system temporary directory. Each is
    /// unlinked as it is created, so nothing is ever left there.
    static final String SPOOL_DIRECTORY = emptyToNull(System.getenv("CN1_HTTP_SPOOL_DIR"));

    private static String emptyToNull(String value) {
        return value == null || value.trim().length() == 0 ? null : value.trim();
    }

    /// Whether a body with these headers may be spooled: binary by the rule
    /// bodyContent applies, and not content-encoded, since an encoded body has
    /// to be decoded -- in memory -- before anyone can read it.
    static boolean isSpoolable(String contentType, String contentEncoding) {
        return isBinaryType(contentType)
                && (contentEncoding == null || contentEncoding.trim().length() == 0
                    || "identity".equalsIgnoreCase(contentEncoding.trim()));
    }
    private static final int READY_CAPACITY = 256;

    /// Bodies at or below this are sent together with the headers in one write.
    /// Sized so an ordinary JSON response fits and a page-sized payload does not;
    /// beyond it the copy costs more than the syscall it saves.
    static final int COMBINED_WRITE_LIMIT = 8192;

    static final byte[] EMPTY_BODY = new byte[0];

    /// The most one read asks for, zero-copy or copying.
    static final int READ_CHUNK = 8192;
    /// One instance, so the pooled JSON path does not intern a literal per call.
    static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";
    /// What a Response with no content type is sent as, on either protocol.
    static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    /// "Sat, 29 Aug 2026 07:11:02 GMT" -- RFC 9110 fixes the width.
    private static final int HTTP_DATE_LENGTH = 29;

    // How long a worker waits, still holding the connection, for the NEXT request
    // before handing it back to the poller.
    //
    // This is the difference between a poller that is re-armed per request and one
    // that is not. Handing the descriptor back costs an epoll_ctl pair, two
    // blocking-mode flips and a cross-thread handoff -- measured against Go, whose
    // netpoller registers a connection once: 2 epoll_ctl, 4 fcntl and 3.9 futex
    // per request against its 0.00, 0.00 and 0.05, with the futex traffic alone
    // 80% of our syscall time.
    //
    // A client that is going to send another request usually sends it within
    // microseconds, so a few milliseconds captures nearly all of them. Set to 0 to
    // hand back immediately, which is the behaviour this replaces.
    //
    // The timeout alone does NOT bound how long a worker keeps a connection: a
    // client that keeps sending is readable every time, so the worker goes round
    // again and holds it indefinitely. Under continuous load that made the pool
    // the limit on concurrent clients -- exactly what the reactor exists to
    // prevent -- and it was invisible in a throughput number, because the
    // connections that DID hold a worker were served at full speed while the rest
    // starved. A fresh connection got no response in five seconds while the
    // benchmark reported 234k requests a second. What bounds it is
    // [#pendingWork] below, plus the burst cap.

    // Which thread takes a ready descriptor from the poller.
    //
    // 0  A dedicated reactor thread calls the poller and DISPATCHES: it
    // deregisters the descriptor, allocates a task, queues it and wakes a
    // worker. That wake is a futex and a context switch, and the descriptor
    // has to be registered again afterwards, so an ordinary request costs
    // two epoll_ctl and a cross-thread handoff on top of its own read and
    // write.
    // 1  The WORKERS call the poller themselves. A worker with nothing to do
    // waits on the same set and serves the first descriptor it is given, on
    // the thread that polled -- no queue, no wake, no task object. The
    // descriptor is armed [Reactor#ONESHOT] so the kernel hands it to
    // exactly one waiter, and re-arming afterwards is a single epoll_ctl.
    //
    // Mode 1 is what Go's scheduler does. `netpoll()` is called from
    // `findRunnable()` on whatever thread has run out of work, and the result is
    // `gp := list.pop(); injectglist(&list); return gp` -- it runs the first
    // ready goroutine ON THE POLLING THREAD and only queues the remainder. A
    // syscall census of the two servers under the same load put us at 6.9x Go's
    // futex rate and 41x its epoll_ctl rate while the read and write counts
    // matched to within 5%, which says the gap is coordination rather than work.

    // 2  ONE worker polls at a time. It serves the first ready descriptor on
    // its own thread and queues the remainder for the others, so a lone
    // event -- the common case -- costs no handoff at all, while a burst
    // pays one wake per SURPLUS descriptor rather than one per request.
    //
    // Mode 2 is what Go actually does, and mode 1 is what it looks like from a
    // distance. The difference is a guard in `findRunnable` that mode 1 has no
    // equivalent of: "we can safely skip it if there are no waiters or A THREAD
    // IS BLOCKED IN NETPOLL ALREADY". Go never has two threads in the poller.
    // Mode 1 puts every worker in `epoll_wait` on one set, so a single arriving
    // event wakes all of them; ONESHOT still guarantees only one RECEIVES the
    // descriptor, but the other wakeups happen anyway and cost more the more
    // workers there are. Measured, that is exactly what mode 1 does: +40% on two
    // workers, +24% on four, and -25% on eight.

    // 3  A VIRTUAL THREAD per connection. Host threads poll and resume; a
    // connection's virtual thread runs until it finishes or asks for bytes
    // that have not arrived, and parks inside the ordinary blocking read.
    // There is no handoff at all, and no thread per connection either.
    //
    // The numbers that motivate mode 3 rather than more tuning of 0 to 2: moving
    // a request between OS threads measured 21181ns on the machine this was built
    // on, switching a virtual thread measured 2.6ns, and the paired experiment
    // over modes 0 to 2 showed the handoff is worth about a third of throughput
    // at four workers while REMOVING it costs about a third at sixteen -- because
    // a pool large enough to hide the handoff is a pool large enough to lose to
    // the OS scheduler. A virtual thread is how a context per connection stops
    // implying an OS thread per connection, which is the assumption that made
    // those two facts irreconcilable.

    /// Whether servers run on virtual threads, one per connection. They do wherever the
    /// build has them, and nothing turns them off: a pool is a ceiling of `workerCount`
    /// slow handlers or open websockets, past which a server accepts nothing. The pool
    /// remains for the builds whose context switch is not written: Java SE, and native
    /// Windows, where create() can only return 0.
    ///
    /// Two other ways, in which the workers polled for themselves, were measured and
    /// removed: they won at four workers and lost at sixteen. The numbers are in the
    /// benchmarks README.
    private static final boolean VIRTUAL_THREADS = VirtualThread.supported();

    /// C stack per connection. Java locals and the operand stack are NOT here --
    /// they live in the virtual thread's own VM state, mapped lazily -- so this
    /// buys call depth rather than data. 64KB holds a few hundred nested Java
    /// frames, well past what an HTTP handler needs, and is mapped lazily too.
    ///
    /// Not final: an application whose handlers are deeper than that raises it
    /// with `requireVirtualThreadStack` before starting a server. Transpiled
    /// Python is one: its frames are large and `re` recurses, and a FastAPI
    /// request overflowed 64KB on its first route match -- a SIGBUS on the
    /// connection's host with nothing but an empty reply to show for it. Plain
    /// static rather than atomic: it is written before the server starts, and
    /// every reader runs on a host thread that start created afterwards.
    private static int vtStackBytes = envIntAtLeast("CN1_HTTP_VT_STACK", 64 * 1024, 1);

    /// Makes every virtual thread this process creates from now on have at
    /// least `bytes` of C stack. Call it before `start`; it only ever raises
    /// the size, so it composes with `CN1_HTTP_VT_STACK` and with other callers.
    /// The stack is mapped lazily, so a generous size costs address space, not
    /// memory.
    ///
    /// #### Parameters
    ///
    /// - `bytes`: the C stack a connection's handler needs
    ///
    /// #### Throws
    ///
    /// - `IllegalStateException`: when a server has already started and `bytes`
    ///   would raise the size. Hosts and connections that exist keep the stack
    ///   they were created with, so a late raise would protect only some of the
    ///   handlers and overflow the others the same way. A call that asks for no
    ///   more than the current size is a no-op at any time.
    public static void requireVirtualThreadStack(int bytes) {
        if (bytes > vtStackBytes) {
            if (LIVE_SERVERS.get() > 0) {
                throw new IllegalStateException("requireVirtualThreadStack(" + bytes
                        + ") was called after a server started; call it before "
                        + "HttpServer.start so every connection gets the stack");
            }
            vtStackBytes = bytes;
        }
    }

    /// Servers that bound their listener and have not been stopped. While any
    /// is live a stack raise could no longer reach every connection, so it is
    /// refused rather than silently partial; a start that failed to bind never
    /// counts, and once the last server stops a raise is accepted again.
    private static final java.util.concurrent.atomic.AtomicInteger LIVE_SERVERS =
            new java.util.concurrent.atomic.AtomicInteger();

    /// How often a virtual-thread host sweeps its deadlines, however busy it is.
    /// The same 250ms the idle poll waits, so a quiet host behaves exactly as
    /// before and a busy one stops being exempt.
    private static final long SWEEP_INTERVAL_MILLIS = 250;

    private static final int KEEPALIVE_LINGER_MILLIS =
            envInt("CN1_HTTP_KEEPALIVE_LINGER_MS", 5);

    /// How long a pool worker looks for more bytes before parking a connection
    /// in the reactor. Never negative: a negative linger means "no wait" on the
    /// keep-alive path, but poll()/select() read it as "wait forever", which
    /// would hold the worker on exactly the client parking exists to release.
    private static final int PARK_PROBE_MILLIS = Math.max(0, KEEPALIVE_LINGER_MILLIS);

    /// How long a worker waits for a request, and for the client to take the
    /// response. A connection that opens and says nothing would otherwise hold a
    /// worker forever, and the pool is bounded on purpose -- open as many silent
    /// connections as there are workers and the server stops answering anyone.
    private static final int SOCKET_TIMEOUT_MILLIS =
            envIntAtLeast("CN1_HTTP_TIMEOUT_MS", 15000, 1);

    /// The slowest upload this server will wait for, in bytes per second.
    ///
    /// 8 KB/s is well under any real link and still bounds a body: 8 MiB has about
    /// seventeen minutes to arrive, and a client sending a byte at a time does not
    /// get them. Set CN1_HTTP_MIN_BODY_RATE to change it.
    private static final int MIN_BODY_BYTES_PER_SECOND =
            envIntAtLeast("CN1_HTTP_MIN_BODY_RATE", 8192, 1);

    /// Ceiling on open connections. Past it a connection is accepted and closed
    /// immediately rather than left in the backlog: refusing is a fast, legible
    /// answer, while a full backlog looks to a client like a server that hangs. Set
    /// to 0 for no ceiling.
    ///
    /// THROUGH THE CLAMP, with zero as its floor. The admission check applies
    /// this only when it is positive, so a value below zero read as "no ceiling"
    /// -- and nobody types -1 at a connection limit meaning to remove the
    /// protection against descriptor and worker exhaustion. Zero says that, and
    /// says it on purpose; a negative is a typo, and takes the default with a line
    /// on stderr saying so.
    private static final int MAX_CONNECTIONS =
            envIntAtLeast("CN1_HTTP_MAX_CONNECTIONS", 4096, 0);

    /// A tunable that must be at least `minimum`, or the default is used instead.
    ///
    /// Some of these settings are DIVISORS or array sizes, and a zero reaches very
    /// different places on the two runtimes: Java SE throws ArithmeticException,
    /// which the reader catches as an ordinary read failure and drops the
    /// connection with no response, while ParparVM answers 0 for an integer
    /// division by zero -- so the packaged binary silently loses the rate part of
    /// its own deadline instead. Neither is what anyone typed 0 hoping for, and a
    /// setting that behaves differently in the dev loop than in production is the
    /// exact divergence this backend keeps being reviewed for.
    ///
    /// Package-visible so the runtime self-test can check the clamp itself on both
    /// arms; the values it guards are read once at class initialisation, which no
    /// test can reach.
    static int atLeast(String name, int value, int minimum) {
        if (value >= minimum) {
            return value;
        }
        System.err.println(name + "=" + value + " is below the minimum of " + minimum
                + "; using the default instead");
        return -1;
    }

    private static int envIntAtLeast(String name, int fallback, int minimum) {
        int value = envInt(name, fallback);
        return atLeast(name, value, minimum) < 0 ? fallback : value;
    }

    private static int envInt(String name, int fallback) {
        String v = System.getenv(name);
        if (v == null || v.length() == 0) {
            return fallback;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException err) {
            return fallback;
        }
    }

    /// Set CN1_HTTP_TRACE=1 to print what the reactor sees. A reactor that is not
    /// reporting readiness looks exactly like a handler that is not responding, and
    /// the only way to tell them apart from outside is to ask which one is silent.
    private static final boolean TRACE = "1".equals(System.getenv("CN1_HTTP_TRACE"));

    private static void trace(String message) {
        if (TRACE) {
            System.err.println("[http] " + (System.currentTimeMillis() % 100000) + " " + message);
        }
    }

    private final ServerSocket listener;
    private final Reactor reactor;
    private final ExecutorService workers;
    private final Handler handler;
    /// See [Forwarding]; null when the forwarding headers are not read.
    private final ForwardedHeaders forwardedHeaders;
    private final Tls tls;
    /// fd to SSL session. Only written when a connection is established or closed,
    /// never per request. A TLS connection genuinely costs an object; the plain
    /// server allocates nothing per idle connection and this map is why that
    /// property does not carry over to TLS.
    private final Map sessions = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// fd to HTTP/2 session, for connections where ALPN settled on h2.
    private final Map http2Sessions = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// fd to WebSocketSession, for connections that upgraded.
    ///
    /// Deliberately the same shape as http2Sessions: a per-descriptor map that
    /// drop() clears while the descriptor is still open. A websocket is a
    /// connection that stopped being HTTP, and every rule that applies to an h2
    /// session applies to one of these.
    private final Map webSockets = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Path to WebSocket endpoint. Written at startup, read on every upgrade.
    private final Map webSocketRoutes =
            java.util.Collections.synchronizedMap(new LinkedHashMap());
    /// Path to the message limit its route was registered with, when it has one.
    private final Map webSocketLimits =
            java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Held across the part of a websocket turn that touches shared state, and
    /// NEVER across a park -- the same rule http2Turns follows, and for the same
    /// reason: stop() must not free a session under a thread inside it, but it also
    /// must not wait on a counter an idle connection holds for ever.
    private final java.util.concurrent.atomic.AtomicInteger webSocketTurns =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicLong webSocketIds =
            new java.util.concurrent.atomic.AtomicLong();
    /// Every accepted descriptor that has not been dropped yet.
    ///
    /// The TLS and HTTP/2 maps only hold the connections that have one of those, so
    /// a plaintext connection appeared in neither and stop() had nothing to close it
    /// with. It would stay open past the drain deadline while the server reported
    /// itself fully stopped.
    private final Map liveConnections = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Pool mode: fd to the native handle of a TLS handshake that is waiting for
    /// the client, parked in the reactor between steps. See stepPooledHandshake.
    private final Map pooledHandshakes = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Pool-mode websockets waiting in the reactor; the entry is the ownership
    /// token (see parkWebSocket).
    private final Map parkedWebSockets = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Pool mode: fd to the absolute deadline of its handshake, which a client
    /// that drip-feeds cannot extend by parking and resuming.
    private final Map pooledHandshakeDeadlines = java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// Pool mode: fd to a connection parked partway through a request head, with
    /// the bytes that arrived so far. See ParkConnection.
    private final Map parkedConns = java.util.Collections.synchronizedMap(new java.util.HashMap());

    /// When each PARKED pooled connection stops being worth keeping.
    ///
    /// The virtual-thread path has this on its hosts, keyed by descriptor and swept
    /// by the poller. The pooled reactor had nothing: it registered the descriptor
    /// and left, and SO_RCVTIMEO cannot expire a socket while no thread is inside
    /// recv, so an accepted connection that said nothing -- or a keep-alive one
    /// re-armed and then abandoned -- stayed in liveConnections for ever. Enough of
    /// them reach MAX_CONNECTIONS and every later client is refused, which is the
    /// cheapest denial of service there is. Every Java SE run and every TLS server
    /// takes this path.
    ///
    /// Only while PARKED: handOff removes the entry, because a connection a worker
    /// is serving is bounded by the request deadlines instead.
    private final Map pooledDeadlines =
            java.util.Collections.synchronizedMap(new java.util.HashMap());
    private volatile boolean running = true; //NOPMD AvoidUsingVolatile - cleared by stop(), read by the reactor and every worker
    private Thread loop;
    /// Released only when stop() has finished draining. See awaitTermination.
    private final Object stopped = new Object();
    private boolean fullyStopped;
    private final java.util.concurrent.atomic.AtomicInteger openConnections =
            new java.util.concurrent.atomic.AtomicInteger();
    // Requests actually being served, as opposed to connections being held.
    //
    // activeRequests counts a worker's whole stay on a connection, which the pool
    // sizing below genuinely wants -- but in virtual-thread mode a worker owns a
    // keep-alive connection for its lifetime and parks between requests, so that
    // number stays positive while the client sits idle. Reported as saturation it is
    // wrong, and stop() waiting on it meant one idle keep-alive client held shutdown
    // for the entire drain window.

    /// HTTP/2 turns inside nghttp2, which stop() has to wait for as well.
    ///
    /// Separate from inFlightRequests rather than folded into it: that one is what
    /// getMetrics reports as active requests, and a connection pumping control
    /// frames or flushing after its last stream is not a request in flight -- but
    /// it IS a reason not to free the session under it.
    private final java.util.concurrent.atomic.AtomicInteger http2Turns =
            new java.util.concurrent.atomic.AtomicInteger();

    /// Whoever wins this owns the teardown; see stop().
    private final java.util.concurrent.atomic.AtomicBoolean stopClaimed =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    private final java.util.concurrent.atomic.AtomicInteger inFlightRequests =
            new java.util.concurrent.atomic.AtomicInteger();

    private final java.util.concurrent.atomic.AtomicInteger activeRequests =
            new java.util.concurrent.atomic.AtomicInteger();
    /// Requests answered, striped one slot per host thread.
    ///
    /// A profile put AtomicLong.incrementAndGet among the hottest symbols in this
    /// server: requestsServed was one CONTENDED atomic per request, and with the
    /// host threads pinned to two cores every increment moved a cache line between
    /// them. Each slot here has a single writer -- the host thread that owns the
    /// connection -- so the increment is a plain add, and the health endpoint sums
    /// the stripes. Slots are 8 longs apart so two hosts never share a cache line,
    /// which is the whole point of striping and easy to leave out by accident.
    ///
    /// Kept alongside requestsServed rather than replacing it: the reactor mode has
    /// no hosts to stripe by, and still uses the atomic.
    private static final int SERVED_STRIPE_STRIDE = 8;
    private long[] servedStripes = new long[0];

    private long servedTotal() {
        long total = requestsServed.get();
        long[] st = servedStripes;
        for (int i = 0 ; i < st.length ; i += SERVED_STRIPE_STRIDE) {
            total += st[i];
        }
        return total;
    }

    private final java.util.concurrent.atomic.AtomicLong requestsServed =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong connectionsAccepted =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong connectionsRefused =
            new java.util.concurrent.atomic.AtomicLong();
    private final long startedAt = System.currentTimeMillis();


    /// How many requests one worker may serve on one connection before handing it
    /// back even when nothing else is waiting.
    ///
    /// A backstop under the pendingWork check rather than the main mechanism: it
    /// bounds the damage if that check is ever wrong. In virtual-thread mode the
    /// cap still applies but its ACTION is to step aside rather than to close --
    /// see where it is used.
    private static final int KEEPALIVE_BURST_LIMIT =
            envInt("CN1_HTTP_KEEPALIVE_BURST", 256);

    /// How many requests may be in flight at once; the pool size.
    private final int workerCount;

    /// Whether THIS server runs on virtual threads, which is not the same question as
    /// whether the build supports them.
    ///
    /// TLS servers included. A TLS descriptor is non-blocking for the session's
    /// life and Tls.readImpl parks on SSL_ERROR_WANT_READ the way a plaintext read
    /// parks on EAGAIN, so an idle TLS client costs a parked virtual thread, not a
    /// host. (It once forced the pool, whose ceiling is workerCount open
    /// websockets; past that nothing was accepted -- the 2026-12-08 BuildCloud
    /// outage.) Decided once, here, because half a server in each mode is neither.
    private final boolean virtualThreads;

    private HttpServer(ServerSocket listener, Reactor reactor, ExecutorService workers,
                       int workerCount, Handler handler, Tls tls) {
        this.listener = listener;
        this.reactor = reactor;
        this.workers = workers;
        this.workerCount = workerCount;
        this.http2ParallelismAtStart = http2StreamParallelismSetting;
        this.handler = handler;
        this.forwardedHeaders = handler instanceof Forwarding
                ? ((Forwarding) handler).forwardedHeaders() : null;
        this.tls = tls;
        this.virtualThreads = workers == null;
    }

    /// Arming used for connection descriptors.
    ///
    /// Plain level-triggered READ, with no ONESHOT and so no re-arm, and affinity
    /// is what makes that safe. A descriptor lives in exactly ONE host's epoll
    /// set, and that host is not polling while it is inside advance() running the
    /// virtual thread, so no second thread can ever be handed a descriptor whose
    /// virtual thread is already running. ONESHOT was guarding against a hazard
    /// that only exists when several threads share a poller.
    ///
    /// What it cost to keep it was an epoll_ctl on every park, which is the exact
    /// syscall Go does not pay: it registers each descriptor once and never
    /// touches epoll again for the life of the connection. A profile of the
    /// plaintext benchmark put epoll_ctl at 4.65% of in-binary self time, so the
    /// re-arm is now gone and a descriptor stays armed for the whole connection.
    ///
    /// ONESHOT was doing one more thing than the hazard above, and dropping it
    /// without replacing that is a use-after-free. The kernel DISARMS on delivery,
    /// so a descriptor whose virtual thread returned RUNNABLE -- queued in the
    /// ring, neither running nor parked -- could not be reported again while it
    /// sat there. Left armed it can be, and advance() would resume a handle the
    /// ring is also about to resume. That invariant is now explicit: the RUNNABLE
    /// path disarms with a remove() and VtHost.armedByFd remembers it, which costs
    /// a syscall on the yield path instead of on every request.
    private static final int CONN_EVENTS = Reactor.READ;

    /// Ready descriptors handed to the pool and not yet picked up.
    ///
    /// The keep-alive linger is bounded by this rather than by its timeout: a
    /// client that keeps sending is readable every time, so a worker would hold
    /// one connection for ever and the pool would become the limit on concurrent
    /// clients. A fresh connection got no response in five seconds while the
    /// benchmark reported 234k requests a second.
    private final java.util.concurrent.atomic.AtomicInteger pendingWork =
            new java.util.concurrent.atomic.AtomicInteger(0);

    /// Set only when a poller-per-worker mode is on; the threads that poll.
    private Thread[] pollers;

    private final java.util.concurrent.atomic.AtomicInteger vtAccepts =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private final java.util.concurrent.atomic.AtomicInteger vtCreateFailures =
            new java.util.concurrent.atomic.AtomicInteger(0);

    public static HttpServer start(String host, int port, int backlog, int workerCount, Handler handler)
            throws IOException {
        return start(host, port, backlog, workerCount, handler, null);
    }

    /// - `tls`: terminate TLS here, or null to serve plaintext (correct behind a
    /// load balancer that already terminated it)
    public static HttpServer start(String host, int port, int backlog, int workerCount,
                                   Handler handler, Tls tls) throws IOException {
        return start(host, port, backlog, workerCount, handler, tls, null);
    }

    /// - `webSockets`: asked for its routes before the listener accepts anything
    ///
    /// The callback runs here rather than on the returned server because this
    /// method binds the listener and starts the poller threads before it returns:
    /// a client arriving in that window would find no websocket routes at all, and
    /// its upgrade would fall through to the ordinary handler and be answered as
    /// HTTP. There is no way to express that mistake through this signature.
    public static HttpServer start(String host, int port, int backlog, int workerCount,
                                   Handler handler, Tls tls, WebSocketRoutes webSockets)
            throws IOException {
        return start(host, port, backlog, workerCount, handler, tls, webSockets, null);
    }

    /// [#start(String,int,int,int,Handler,Tls,WebSocketRoutes)], tracing its
    /// requests with `tracer` from the first one it accepts. Set afterwards, a
    /// request accepted in between found no tracer of this server's and was
    /// reported to the process-wide one -- another server's service and
    /// credentials. Tracing.NONE marks a server that traces nothing.
    static HttpServer start(String host, int port, int backlog, int workerCount,
                            Handler handler, Tls tls, WebSocketRoutes webSockets,
                            Tracer tracer) throws IOException {
        // The class library's host, as Backend installs it: it is what lets a
        // java.util.concurrent wait on one of this server's virtual threads nap
        // instead of blocking the host under it. A server started without the
        // framework (a bare handler) otherwise ran with the default host, and two
        // Semaphore waiters took both hosts. Idempotent.
        ClassLibraryHost.install();
        // BEFORE THE BIND, because the two arms failed this differently and both
        // badly. Java SE's Executors.newFixedThreadPool throws for a non-positive
        // count -- but only after the listener and the reactor are open, so the
        // port stayed bound and a caller retrying on it met "address already in
        // use" instead of the argument error. The packaged runtime's thread pool
        // simply created no workers and handed back a server that accepts
        // connections and queues them forever, which is worse than either. One
        // check here and neither can happen.
        if (workerCount < 1) {
            throw new IOException("workerCount must be at least 1, not " + workerCount);
        }
        ServerSocket listener = ServerSocket.bind(host, port, backlog);
        Reactor reactor;
        try {
            reactor = Reactor.create();
        } catch (IOException err) {
            listener.close();
            throw err;
        }
        try {
            ServerSocket.setBlocking(listener.getFd(), false);
            reactor.add(listener.getFd(), CONN_EVENTS);
        } catch (IOException err) {
            // Both of these can fail -- descriptor exhaustion reaches epoll_ctl as
            // readily as anything else -- and they sit AFTER the bind and the
            // reactor, with no HttpServer in existence yet for the caller to close.
            // Left uncovered, the port stayed bound so a retry met "address already
            // in use", and each attempt leaked another poller descriptor. The same
            // cleanup the Reactor.create() above and the virtual-thread setup below
            // already get.
            reactor.close();
            listener.close();
            throw err;
        }

        // No worker pool in virtual-thread mode. workers.execute() is reached only
        // from handOff(), which is reached only from pump(), which runs only in
        // the branch below this one -- so in this mode every pooled thread is
        // created, parked, and never given anything to do.
        //
        // They are not free. Each is a Java thread of control: the collector
        // conservatively scans its native stack and its 258KB object stack on
        // every cycle, and stop-the-world sets threadBlockedByGC on each and
        // spins `while(t->threadActive)` waiting for it. Measured on two pinned
        // cores with the host count held equal by the clamp above -- so the pool
        // size was the only variable -- WORKERS=64 segfaulted 2 runs in 6 and
        // WORKERS=4 survived 6 of 6. Throughput was unaffected when it did not
        // crash (265k either way), so this buys robustness rather than speed.
        // TLS included: Tls.readImpl parks on WANT_READ exactly as a plaintext recv
        // parks on EAGAIN, so a TLS connection costs a parked virtual thread like
        // any other. It used to force the pool, and a pool is a hard ceiling: a
        // websocket holds a worker for its whole life, so a server with as many
        // open websockets as workers stopped accepting anything at all.
        final HttpServer server = new HttpServer(listener, reactor,
                VIRTUAL_THREADS ? null : Executors.newFixedThreadPool(workerCount),
                workerCount, handler, tls);
        // Counted only now, with the listener bound: a start that threw above
        // leaves the stack size free to raise.
        LIVE_SERVERS.incrementAndGet();
        if (tracer != null) {
            server.serverTracer = tracer;
        }
        // Before any thread that could accept a connection exists. A callback that
        // throws takes the whole start down rather than leaving a server running
        // with half its routes -- the same answer a Handlers factory gets.
        if (webSockets != null) {
            try {
                webSockets.register(server.new Registry());
            } catch (IOException err) {
                abandonStart(listener, server);
                throw err;
            } catch (Exception err) {
                abandonStart(listener, server);
                throw new IOException("the websocket routes could not be registered: " + err, err);
            }
        }
        if (VIRTUAL_THREADS) {
            // A poller PER HOST, because affinity is enforced by the poller: a
            // descriptor registered in one host's set can only ever be reported
            // to that host, so its virtual thread cannot run anywhere else. The
            // listener lives in host 0's set, so exactly one host accepts and
            // hands each new connection to its permanent owner.
            // HOSTS TRACK CORES, not the caller's expected concurrency.
            //
            // In this mode workerCount stops meaning "how many requests may be in
            // flight" -- the virtual threads supply that, one per connection --
            // and a host thread is only useful while there is a core free to run
            // it on. Past that they contend for the cores the server needs:
            // measured on two pinned cores, 16 hosts served 117 requests where 2
            // served 257297. Unpinned, with cores to spare, 2 through 32 all
            // behave, so the ceiling has to come from the machine at runtime.
            //
            // Clamped rather than obeyed, because a caller asking for 64 workers
            // is asking for concurrency, and in this mode that request is
            // answered by the virtual threads instead.
            int hostCount = workerCount;
            int cores = ServerSocket.availableProcessors();
            if (hostCount > cores) {
                hostCount = cores;
            }
            if (hostCount < 1) {
                hostCount = 1;
            }
            hostCount = server.claimHosts(hostCount);
            if (hostCount == 0) {
                abandonStart(listener, server);
                throw new IOException("this process already runs servers on all "
                        + HOST_SERVERS.length + " virtual-thread hosts it can have");
            }
            server.vtHosts = new VtHost[hostCount];
            // One cache line per host, so the stripes never share one.
            server.servedStripes = new long[hostCount * SERVED_STRIPE_STRIDE];
            // UNDER CLEANUP, because everything from here can fail and the caller
            // gets no HttpServer to close when it does. Reactor.create() is a
            // descriptor and Thread.start() is a thread, so descriptor or memory
            // exhaustion throws HERE -- after the listener is bound, after the
            // reactor is open, and after the hosts were claimed above. Left as it
            // was, the port stayed bound so a retry met "address already in use",
            // and the hosts stayed taken -- from a failure that was transient.
            try {
                for (int iter = 0 ; iter < hostCount ; iter++) {
                    server.vtHosts[iter] = new VtHost(iter == 0 ? reactor : Reactor.create());
                    // So a background task handed to this host runs now rather
                    // than after the host's poll times out. Without one the task
                    // still runs, just up to a poll interval later.
                    int[] wake = Reactor.createWakePipe();
                    if (wake != null) {
                        server.vtHosts[iter].wakeRead = wake[0];
                        server.vtHosts[iter].wakeWrite = wake[1];
                        server.vtHosts[iter].poller.add(wake[0], Reactor.READ);
                    }
                }
                server.pollers = new Thread[hostCount];
                for (int iter = 0 ; iter < hostCount ; iter++) {
                    final int index = iter;
                    server.pollers[iter] = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                server.runVirtualThreadHost(index);
                            } finally {
                                server.releaseHosts();
                            }
                        }
                    });
                    server.startHolding(server.pollers[iter]);
                }
                Thread supervisor = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            server.superviseHosts();
                        } finally {
                            server.releaseHosts();
                        }
                    }
                });
                supervisor.setDaemon(true);
                server.startHolding(supervisor);
            } catch (IOException err) {
                abandonStart(listener, server);
                throw err;
            } catch (RuntimeException err) {
                // Thread.start() answers with one of these, and OutOfMemoryError
                // is not caught on purpose: there is nothing left to clean up
                // with.
                abandonStart(listener, server);
                throw err;
            }
        } else {
            server.loop = new Thread(new Runnable() {
                @Override
                public void run() {
                    server.pump();
                }
            });
            server.loop.start();
        }
        return server;
    }

    /// Undoes a start that failed after the listener was bound.
    ///
    /// The order matters and is the same as stop()'s: stop the loops, wait for
    /// them to leave their reactors, then close. A poller already started is
    /// inside its reactor, and closing that under it is the use-after-free stop()
    /// goes out of its way to avoid -- a failed start is not a reason to take the
    /// process down with it.
    private static void abandonStart(ServerSocket listener, HttpServer server) {
        // The caller never gets this server, so nothing will stop() it: give
        // back the live count start() took, or every later stack raise is refused.
        if (server.stopClaimed.compareAndSet(false, true)) {
            LIVE_SERVERS.decrementAndGet();
        }
        server.running = false;
        server.hostsMayEnd = true;
        if (server.pollLoopsEnded(POLL_LOOP_JOIN_MILLIS)) {
            server.closePollers();
        }
        listener.close();
        server.retireFromHosts();
    }

    /// Whether this server speaks TLS, so a client of it must use https.
    public boolean isSecure() {
        return tls != null;
    }

    public int getPort() {
        return listener.getPort();
    }

    /// Connections currently open.
    public int getOpenConnections() {
        return openConnections.get();
    }

    /// Requests being handled right now. This is what saturation looks like.
    public int getActiveRequests() {
        return inFlightRequests.get();
    }

    /// A snapshot for a health or metrics endpoint. "draining" is what a load
    /// balancer needs to see to take this instance out of rotation before it stops
    /// answering.
    public Map getMetrics() {
        Map out = new LinkedHashMap();
        out.put("status", running ? "ok" : "draining");
        out.put("uptimeSeconds", Long.valueOf((System.currentTimeMillis() - startedAt) / 1000L));
        out.put("openConnections", Integer.valueOf(openConnections.get()));
        out.put("activeRequests", Integer.valueOf(inFlightRequests.get()));
        out.put("webSocketConnections", Integer.valueOf(webSockets.size()));
        out.put("requestsServed", Long.valueOf(servedTotal()));
        out.put("connectionsAccepted", Long.valueOf(connectionsAccepted.get()));
        out.put("connectionsRefused", Long.valueOf(connectionsRefused.get()));
        out.put("tls", tls == null ? "off" : "on");
        out.put("http2Connections", Integer.valueOf(http2Sessions.size()));
        // A descriptor handed to a Response and not yet closed. Reported
        // because nothing else can see one that escapes: the process limit is
        // enormous, so a leak surfaces hours later as a server that cannot
        // accept sockets, with nothing pointing at the cause.
        out.put("openStaticFiles", Integer.valueOf(StaticFiles.openFileCount()));
        // Only when tracing is on, so a server that does not trace reports
        // exactly what it always has.
        // The process's tracer: one process runs one Backend (Backend.claimProcess),
        // so it is this server's. Two servers with different tracers in one JVM
        // is not a supported shape and is refused at start.
        Tracing.metrics(out);
        return out;
    }

    /// Blocks until the server has fully stopped, draining included.
    ///
    /// A caller's main() must do this or something equivalent: the reactor and the
    /// workers run on threads ParparVM creates DETACHED, so when main returns the
    /// process exits and takes them with it -- silently, with status 0, which from
    /// outside looks exactly like a server that refuses connections.
    ///
    /// Waiting on the reactor THREAD is not enough, and that was a real bug: stop()
    /// clears the running flag, the loop returns on its next timeout, main wakes up
    /// and the process ends while a worker is still writing a response. This waits
    /// on the drain finishing instead.
    public void awaitTermination() {
        synchronized (stopped) {
            while (!fullyStopped) {
                try {
                    stopped.wait();
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
        // AND THEN THE LAST RESPONSE. fullyStopped can be reached with work still
        // outstanding -- that is the deliberate path where a handler is inside a
        // request and the sessions are left alone rather than freed under it --
        // and a handler that called stop() itself is exactly that case. Returning
        // here on the flag alone let main() return, and the process takes its
        // detached threads with it, so the response to the request that asked for
        // the shutdown was dropped on the way out.
        //
        // Bounded, because this must not become a way to hang a shutdown: after
        // the grace the caller gets control back whatever is still running.
        long limit = System.currentTimeMillis() + SESSION_RELEASE_GRACE_MILLIS;
        while (System.currentTimeMillis() < limit && workOutstanding()) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /// Stops accepting, lets in-flight requests finish, then closes what is left.
    ///
    /// The order matters. Closing the listener first means no new work arrives while
    /// the pool drains; draining before closing connections means a request already
    /// being served gets to produce its response instead of having the socket pulled
    /// out from under it, which is what a client sees as a truncated reply.
    public void stop(int drainMillis) {
        // CLAIMED, so one teardown runs however many callers ask for it. Two
        // shutdown paths overlapping -- a signal handler and the application's own
        // cleanup is the ordinary pair -- both snapshotted the same live
        // descriptors and ran the raw close below, which bypasses drop()'s
        // ownership check: the first close releases the number and the second
        // closes whatever has since been given it. Both also reached the
        // unsynchronized Tls.close(), freeing one native context twice.
        //
        // The loser WAITS for the winner rather than returning, so stop() keeps the
        // contract every caller already had: when it returns, the server is down.
        // Returning early instead would let a second caller carry on while the
        // teardown is still running -- its hosts not yet released,
        // descriptors not yet closed -- and that is a difference this file's own
        // callers would feel.
        //
        // Bounded, though, because a handler that calls stop() must not be able to
        // wedge itself against a drain that is waiting for that same handler: the
        // bound is the whole teardown the winner is allowed, and after it this
        // returns whether or not the winner finished.
        if (stopClaimed.compareAndSet(false, true)) {
            LIVE_SERVERS.decrementAndGet();
        } else {
            long limit = System.currentTimeMillis() + drainMillis
                    + SESSION_RELEASE_GRACE_MILLIS + POLL_LOOP_JOIN_MILLIS;
            synchronized (stopped) {
                while (!fullyStopped && System.currentTimeMillis() < limit) {
                    try {
                        stopped.wait(50);
                    } catch (InterruptedException err) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            return;
        }
        // THE CALLER'S OWN REQUEST, when a handler is what asked for the shutdown.
        // It holds one in-flight request and one active connection that cannot be
        // released until this call returns, so draining to zero is waiting for
        // something this thread is itself holding: the whole window elapsed, and
        // the sweep then closed the descriptor the reply was owed on, so the
        // caller of that endpoint got a dropped connection instead of an answer.
        Object servingFd = SERVING_FD.get();
        int callerFd = servingFd == null ? -1 : ((Integer) servingFd).intValue();
        // Before the drain window, so a well-behaved peer has that window to
        // answer. A websocket never ends on its own -- waiting for one to finish
        // is waiting forever -- and simply closing the socket makes every client
        // report an abnormal close for what was an orderly shutdown. 1001 is the
        // code that says "the server is going away", and the peer's echo brings
        // the connection down through the ordinary path.
        // UPGRADES OFF FIRST. The goodbye pass below snapshots the open sessions,
        // and an upgrade completing just after that snapshot is missed entirely:
        // it releases its activeRequests count while idle so the drain finishes,
        // and retirement then shuts its descriptor down without ever sending the
        // 1001 -- so a client the server was deliberately closing sees an abnormal
        // 1006 instead. Refusing upgrades before the snapshot closes the gap.
        acceptingUpgrades = false;
        // A quarter of the drain window at most, so the goodbyes cannot eat the
        // time the requests in flight were promised.
        closeWebSocketsForShutdown(Math.max(1, Math.min(drainMillis / 4, 2000)));
        finishParkedWebSocketsForShutdown();
        // Background tasks on virtual threads get the same window as the requests:
        // each host keeps resuming its own after the loop below ends -- a yielded
        // task can only ever run on the host it started on -- and the sweep waits
        // for them before it frees anything.
        taskDrainDeadline = System.currentTimeMillis() + drainMillis;
        outputDrainDeadline = System.currentTimeMillis() + drainMillis;
        running = false;
        synchronized (acceptLock) {     // whoever is accepting is done, and nobody starts
            reactor.remove(listener.getFd());
            listener.close();
        }
        wakeHosts();
        // Before the pool stops taking work: responses parked mid-write have no
        // worker, and the reactor stops dispatching, so each is handed to one
        // here and finished within the drain window -- as the synchronous write
        // they replace was. One parked after this snapshot sees running false
        // in parkOutput and does the same.
        finishParkedOutputsForShutdown();
        if (workers != null) {           // null in virtual-thread mode; see start()
            workers.shutdown();
        }
        long deadline = System.currentTimeMillis() + drainMillis;
        // Waits on requests IN FLIGHT, not on open connections: an idle keep-alive
        // connection has nothing to finish and would otherwise hold the shutdown
        // open for the whole window for no reason.
        //
        // http2Turns as well, which this loop was missing when that counter was
        // added: a turn holds the session and is not a request in flight, so a
        // connection pumping frames was not waited for here at all.
        //
        // NOT covered, deliberately: a response already handed to nghttp2 whose
        // DATA frames are still waiting on the peer's flow-control window. No
        // worker is inside that connection, so nothing here can see it -- and the
        // way to see it, asking the session whether it still wants to write, means
        // calling into nghttp2 from THIS thread while a worker may be inside the
        // same session, which is the race the descriptor-first teardown below
        // exists to avoid. Answering it safely needs the worker to record the
        // answer at the end of its own turn; until then such a response can still
        // be cut short by a stop(), and that is a smaller fault than a native data
        // race during shutdown.
        while (System.currentTimeMillis() < deadline && workOutstandingBesidesCaller(callerFd)) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        awaitTaskDrain(callerFd);
        // Whatever is still open at the deadline is an idle keep-alive connection or
        // a request that overran; both have to be closed rather than held forever.
        //
        // The DESCRIPTOR first, and only the descriptor. A worker past the deadline
        // may be sitting inside SSL_read or nghttp2 on this very connection, and
        // freeing the session under it is a native use-after-free -- a crash during
        // shutdown, which is exactly when the remaining work is least recoverable.
        // Shutting the socket down instead unblocks that worker: its next read fails,
        // and it takes its own connection down through drop(), which frees the
        // session and closes the descriptor on the thread that was using it.
        retireWebSocketsForShutdown();
        java.util.Iterator live = new ArrayList(liveConnections.keySet()).iterator();
        while (live.hasNext()) {
            int fd = ((Integer) live.next()).intValue();
            if (fd == callerFd) {
                // The one connection that must survive the sweep: this thread is
                // inside its handler and has a response still to write. Closing it
                // here is closing the answer to the request that asked for the
                // shutdown.
                continue;
            }
            if (deferredCloses.containsKey(Integer.valueOf(fd))) {
                // A websocket writer is still inside this descriptor. Closing it
                // frees a number that thread is about to use -- the whole reason
                // retireWebSocketsForShutdown deferred it. sweepDeferredCloses
                // closes it when the writer leaves.
                continue;
            }
            // shutdown(2), never close(2). The number stays in liveConnections, so
            // whoever ends this connection -- the worker this wakes, through drop(),
            // or releaseStranded(), also through drop() -- closes it.
            // A close here made that a SECOND close of a number the kernel may
            // already have handed to an unrelated socket: an accept, a curl
            // connection, another server's listener. The late worker could also
            // read the stranger's request off that number and write its own
            // server's answer into it (an outbound Web call to a peer answering
            // "pong" came back "ok", the body of a server stopped checks earlier).
            // shutdown breaks the connection in both directions, so a worker blocked
            // on it wakes exactly as before, but frees no number; drop() is the only
            // place a connection's descriptor is closed, and it closes it once.
            //
            // Under the map's own lock, which drop() takes to remove the number before it
            // closes it: requests still run here, and one of them can end its connection
            // and be given the number again for a socket of its own.
            synchronized (liveConnections) {
                if (liveConnections.containsKey(Integer.valueOf(fd))) {
                    ServerSocket.shutdown(fd);
                }
            }
        }
        // Then give those workers a moment to notice and unwind. Freeing a session
        // while one is still inside it is the thing being avoided, so the sweep below
        // waits for the count to reach zero rather than assuming it has.
        long freeBy = System.currentTimeMillis() + SESSION_RELEASE_GRACE_MILLIS;
        while (System.currentTimeMillis() < freeBy && workOutstandingBesidesCaller(callerFd)) {
            try {
                Thread.sleep(20);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        // The wait above ends on the count reaching zero OR on the grace period
        // expiring, and only the first of those means nothing is running. A
        // handler still inside a request holds the very TLS and HTTP/2 sessions
        // the sweeps below free, and would then write its response through freed
        // native memory -- so when the window expired with work outstanding, the
        // sessions are left alone. That leaks one per live connection, which a
        // process about to exit does not care about and a use-after-free is not
        // a trade for.
        //
        // The virtual-thread hosts have to be gone as well, not only idle: what is
        // released below is what they poll and resume.
        if (workOutstanding() || !hostsEnded()) {
            retireFromHosts();
            synchronized (stopped) {
                fullyStopped = true;
                stopped.notifyAll();
            }
            // The sweep above only SHUT the connections down; their descriptors
            // are closed by drop(), once. A connection with a worker drops itself
            // when that worker wakes, but an idle one in reactor mode has nobody:
            // the poll loop is gone. Returned here with nothing more, those stayed
            // open and registered for the life of the process, one set per
            // stop/start cycle. So the release this path skips still happens,
            // later, on a thread of its own, once the last handler has left --
            // the point at which it is safe, for the reason given above.
            Thread reaper = new Thread(new Runnable() {
                @Override
                public void run() {
                    long giveUpAt = System.currentTimeMillis() + STRANDED_RELEASE_WAIT_MILLIS;
                    while (workOutstanding() || !hostsEnded()) {
                        if (System.currentTimeMillis() > giveUpAt) {
                            // A handler that never returns keeps its sessions in
                            // use; freeing them under it is the crash this path
                            // exists to avoid, so they are left, as before. The hosts
                            // end by themselves once it does return: nobody will ask
                            // again, and they would keep their places in HOST_SERVERS.
                            hostsMayEnd = true;
                            wakeHosts();
                            return;
                        }
                        try {
                            Thread.sleep(50);
                        } catch (InterruptedException err) {
                            return;
                        }
                    }
                    releaseStranded();
                }
            });
            reaper.setDaemon(true);
            reaper.start();
            return;
        }
        releaseStranded();
        retireFromHosts();
        synchronized (stopped) {
            fullyStopped = true;
            stopped.notifyAll();
        }
    }

    /// How long a stop() that returned with handlers still running keeps waiting,
    /// on its own thread, to release the connections and sessions it left.
    private static final long STRANDED_RELEASE_WAIT_MILLIS = 600000L;

    /// Releases what no worker will: idle connections, parked virtual threads, the
    /// sessions and pollers. Only once nothing is inside a request.
    private void releaseStranded() {
        // Anything still registered had no worker to take it down -- an idle
        // connection in reactor mode, where nothing runs for it once its descriptor
        // is gone. With no request in flight there is no one left to race, so these
        // are safe to release here, and leaving them would leak a native session per
        // connection for the life of the process.
        // The parked VIRTUAL THREADS first, because drop() cannot reclaim them.
        // A connection parked between requests holds a handle in its host's table
        // and no request in flight, so the wait above finds nothing to wait for and
        // comes straight here. drop() then closes the descriptor and returns,
        // leaving the handle -- and its native stack and VM thread registration --
        // allocated. sweepDeadlines is what normally frees those, and it runs from
        // the poll loop, which `running = false` has already ended. The process
        // keeps every one of them, which matters precisely because
        // a server CAN be started again here.
        freeParkedVirtualThreads();
        java.util.Iterator stranded = new ArrayList(liveConnections.keySet()).iterator();
        while (stranded.hasNext()) {
            drop(((Integer) stranded.next()).intValue());
        }
        lingeringClose.stop();
        // Belt and braces: a session recorded for a descriptor that was already
        // dropped would otherwise never be freed.
        synchronized (sessions) {
            java.util.Iterator it = new ArrayList(sessions.keySet()).iterator();
            while (it.hasNext()) {
                Object key = it.next();
                Object session = sessions.remove(key);
                if (session != null) {
                    Tls.closeSession(((Long) session).longValue());
                }
            }
        }
        synchronized (http2Sessions) {
            java.util.Iterator it = new ArrayList(http2Sessions.keySet()).iterator();
            while (it.hasNext()) {
                Object key = it.next();
                Object h2 = http2Sessions.remove(key);
                if (h2 != null) {
                    ((Http2) h2).close();
                }
                if (key instanceof Integer) {
                    abandonHttp2Spans(((Integer) key).intValue());
                }
            }
        }
        if (tls != null) {
            tls.close();
        }
        // THE POLLERS, which nothing closed. Each Reactor owns an epoll or kqueue
        // descriptor -- a Selector on Java SE -- so a process that stops and starts
        // a server leaked one per cycle until it ran out of descriptors.
        //
        // Only on THIS path, and only once the loops have left them. The early
        // return above leaves workers running and they reach the reactor; closing
        // it under one is the same use-after-free the session sweeps go out of
        // their way to avoid, and the same trade is taken there -- a process about
        // to exit can afford a descriptor, and cannot afford a crash.
        if (pollLoopsEnded(POLL_LOOP_JOIN_MILLIS)) {
            closePollers();
        }
    }

    // Whether any worker is queued, running, or inside a request or an h2 turn.
    //
    // ALL FOUR counters, which is the point of having one predicate. The drain
    // loops waited on inFlightRequests and http2Turns alone, and both of those are
    // still zero while a task sits in the pool's queue or a worker is handshaking
    // or parsing a request line -- so a stop() could decide nothing was running,
    // free the TLS and HTTP/2 sessions, and let a task ExecutorService.shutdown()
    // still permits run straight into them. pendingWork covers the queued window
    // and activeRequests the worker's whole stay on a connection; both already
    // existed and neither was consulted here.
    //
    // The comment on the first drain loop records http2Turns being added to one
    // loop and not the others, which is this same drift once already. One method
    // is what stops it happening a third time.

    /// The descriptor whose request this thread is currently serving, or null.
    ///
    /// For stop(): a handler that calls it is itself the work being drained, so
    /// a shutdown from inside a request waited out the whole window for a request
    /// that could not finish until the shutdown returned, then closed the very
    /// descriptor the reply was owed on. The handler's caller got a dropped
    /// connection instead of an acknowledgement.
    ///
    /// A ThreadLocal really is per VIRTUAL thread here, not per host: two
    /// connections interleaved on one host each read back their own value and
    /// neither saw the other's. Measured rather than assumed, because everything
    /// else in this file that is per host is per host precisely because the
    /// virtual threads share it.
    private static final ThreadLocal SERVING_FD = new ThreadLocal();

    /// Whether the request this thread serves is an HTTP/2 turn; see stop().
    private static final ThreadLocal SERVING_H2 = new ThreadLocal();
    /// Set while a websocket callback is running, so stop() called from inside one
    /// can discount the turn that callback is itself holding.
    private static final ThreadLocal SERVING_WS = new ThreadLocal();
    /// Set while a websocket handshake runs application code -- the router,
    /// getSubprotocols(), onOpen() -- holding only its connection.
    private static final ThreadLocal SERVING_UPGRADE = new ThreadLocal();

    /// The headers a refusal this server invented may carry: none of the handler's.
    ///
    /// The 503s above replace a response the server could not send, and they
    /// were submitted with that response's own header list. A login handler's
    /// Set-Cookie therefore went out on a 503 that said the operation was
    /// unavailable -- the client is told the request failed and is authenticated
    /// anyway -- and a validator or cache directive went out describing a body
    /// that was never sent. What the server says on its own behalf is the status,
    /// and nothing the handler wrote belongs to it.
    private static List refusalHeaders() {
        return new ArrayList();
    }

    /// Whether the calling thread is serving a request or a websocket callback of
    /// some server -- work a stop() drain waits for.
    static boolean servingOnThisThread() {
        return SERVING_FD.get() != null || Boolean.TRUE.equals(SERVING_WS.get())
                || Boolean.TRUE.equals(SERVING_H2.get())
                || Boolean.TRUE.equals(SERVING_UPGRADE.get());
    }

    /// workOutstanding(), minus what the calling handler is itself holding.
    ///
    /// A handler that calls stop() holds one in-flight request and one active
    /// connection, and neither can be released until stop() returns -- so the
    /// drain has to discount them or it waits for itself. Any OTHER work still
    /// counts, which is the part of the drain worth having.
    private boolean workOutstandingBesidesCaller(int callerFd) {
        // THE WEBSOCKET DISCOUNT COMES FIRST, because SERVING_FD is only set
        // around ordinary HTTP handlers -- so a websocket callback calling stop()
        // has callerFd == -1 and used to take the early return below, which meant
        // the discount added for it could never run. A marker nothing reaches is
        // not a control.
        if (Boolean.TRUE.equals(SERVING_WS.get())) {
            return inFlightRequests.get() > 0 || activeRequests.get() > 0
                    || connectionsBeingServed() > 1
                    || http2Turns.get() > 0 || webSocketTurns.get() > 1
                    || pendingWork.get() > 0;
        }
        if (Boolean.TRUE.equals(SERVING_UPGRADE.get())) {
            // A handshake holds its connection and nothing else: no request is
            // in flight for it and no websocket turn is running yet.
            return inFlightRequests.get() > 0
                    || activeRequests.get() + connectionsBeingServed() > 1
                    || http2Turns.get() > 0 || webSocketTurns.get() > 0
                    || pendingWork.get() > 0;
        }
        if (callerFd < 0) {
            return workOutstanding();
        }
        // AND THE TURN, on HTTP/2. serveHttp2 holds a turn for as long as the
        // handler runs, exactly as the request and the connection are held, so
        // leaving it counted meant an h2 handler calling stop() still waited out
        // both windows in full -- the counter it was waiting for was its own.
        int ownTurn = Boolean.TRUE.equals(SERVING_H2.get()) ? 1 : 0;
        // AND THE WEBSOCKET TURN, for the same reason. A callback that calls
        // stop() owns a turn it cannot give back until stop() returns, so
        // without this the shutdown waits out the whole drain window and then
        // the release grace for a counter that is its own.
        int ownWsTurn = Boolean.TRUE.equals(SERVING_WS.get()) ? 1 : 0;
        return inFlightRequests.get() > 1
                || activeRequests.get() + connectionsBeingServed() > 1
                || http2Turns.get() > ownTurn || webSocketTurns.get() > ownWsTurn
                || pendingWork.get() > 0;
    }

    private boolean workOutstanding() {
        return inFlightRequests.get() > 0 || http2Turns.get() > 0
                || webSocketTurns.get() > 0
                || pendingWork.get() > 0 || activeRequests.get() > 0
                || connectionsBeingServed() > 0;
    }

    /// The connections the stopping virtual-thread hosts are still answering.
    ///
    /// Counted by the hosts, and only while the server stops: see
    /// [#settleStoppingHost]. A worker counts its stay on a connection in
    /// activeRequests, but a virtual thread stays on its connection for the whole
    /// life of it, the wait for a next request that may never come included -- so
    /// counting that stay made one idle keep-alive connection hold every stop() for
    /// the whole drain window (issue 6524).
    private int connectionsBeingServed() {
        VtHost[] hosts = vtHosts;
        if (hosts == null || running) {
            return 0;
        }
        int count = 0;
        for (VtHost host : hosts) {
            if (host != null) {
                synchronized (host.inbox) {
                    // One that has not looked yet is inside somebody's turn.
                    count += host.settled ? host.beingServed : 1;
                }
            }
        }
        return count;
    }

    /// Ends every host's poll now rather than when its timeout runs out.
    private void wakeHosts() {
        VtHost[] hosts = vtHosts;
        if (hosts == null) {
            return;
        }
        for (VtHost host : hosts) {
            if (host != null) {
                synchronized (host.inbox) {
                    // Under the lock that closes the pipe, for submitVirtualTask's reason.
                    if (!host.inboxClosed && host.wakeWrite >= 0) {
                        Reactor.wake(host.wakeWrite);
                    }
                }
            }
        }
    }

    /// Set once stop() needs nothing more from the hosts: each ends when the last
    /// connection and task it is running does.
    private volatile boolean hostsMayEnd; //NOPMD AvoidUsingVolatile - set by stop(), read by every host thread

    /// Lets the virtual-thread hosts end, and answers whether they all have. Always
    /// true without them.
    private boolean hostsEnded() {
        if (vtHosts == null) {
            return true;
        }
        hostsMayEnd = true;
        wakeHosts();
        // A virtual thread that stops the server is on one of them, and joining it
        // from there is waiting for itself.
        return !VirtualThread.isVirtual() && pollLoopsEnded(POLL_LOOP_JOIN_MILLIS);
    }

    /// The application's answer to a request, or null. The one place its handler is
    /// called, so that a long one shares its host; see VirtualThread.sliced.
    private Response handled(Request request) throws Exception {
        boolean before = VirtualThread.isSliced();
        VirtualThread.sliced(true);
        try {
            return handler.handle(request);
        } finally {
            VirtualThread.sliced(before);
        }
    }

    /// Lets the application write a streamed body. A turn may end in it as it may in the
    /// handler: an export can compute for as long before it writes anything.
    private static void writeBody(BodyWriter writer, OutputStream output) throws IOException {
        boolean before = VirtualThread.isSliced();
        VirtualThread.sliced(true);
        try {
            writer.writeTo(output);
        } finally {
            VirtualThread.sliced(before);
        }
    }

    /// How long stop() waits for the poll loops before giving up on closing them.
    private static final int POLL_LOOP_JOIN_MILLIS = 2000;

    /// Waits for every poll loop to end, and answers whether they all did.
    private boolean pollLoopsEnded(long millis) {
        long deadline = System.currentTimeMillis() + millis;
        boolean all = true;
        Thread[] threads = pollers;
        if (threads != null) {
            for (Thread thread : threads) {
                // Every one of them, not just until the first that outstays its
                // welcome: a poller still inside its reactor is exactly the one
                // whose reactor must be left alone.
                all = endedBy(thread, deadline) && all;
            }
        }
        return endedBy(loop, deadline) && all;
    }

    private boolean endedBy(Thread thread, long deadline) {
        if (thread == null) {
            return true;
        }
        long left = deadline - System.currentTimeMillis();
        try {
            thread.join(left > 0 ? left : 1);
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
        }
        return !thread.isAlive();
    }

    /// Closes every reactor exactly once.
    private void closePollers() {
        VtHost[] hosts = vtHosts;
        if (hosts != null) {
            for (VtHost host : hosts) {
                if (host != null) {
                    releaseTaskInbox(host);
                }
                // Host 0 SHARES the main reactor (see start()), so closing every
                // host's poller and then the reactor would close that one twice --
                // a double free of one descriptor, not the release of two.
                if (host != null && host.poller != reactor) { //NOPMD CompareObjectsWithEquals - the same reactor instance, see above
                    host.poller.close();
                }
            }
        }
        reactor.close();
    }

    /// Frees every virtual thread still parked on a connection, at shutdown.
    ///
    /// Only safe because nothing is running by the time it is called: [#hostsEnded]
    /// has answered true, so no host can resume one of these handles, and a handle that
    /// is freed while its thread could still be resumed is a use-after-free -- the same
    /// hazard the RUNNABLE path guards with poller.remove().
    private void freeParkedVirtualThreads() {
        VtHost[] hosts = vtHosts;
        if (hosts == null) {
            return;
        }
        for (VtHost host : hosts) {
            if (host == null) {
                continue;
            }
            for (int fd = 0 ; fd < host.vtByFd.length ; fd++) {
                long handle = host.handleFor(fd);
                if (handle != 0) {
                    host.setHandle(fd, 0);
                    host.setDeadline(fd, 0);
                    VirtualThread.free(handle);
                    closeLeft(host, fd);
                }
            }
        }
    }

    /// Takes `wanted` of the process's hosts for this server, or as many as there are
    /// side by side, and answers how many: 0 when every one is taken. The caller holds
    /// them until [#retireFromHosts].
    private int claimHosts(int wanted) {
        synchronized (HOST_SERVERS) {
            int best = 0;
            int bestBase = 0;
            int run = 0;
            for (int iter = 0 ; iter < HOST_SERVERS.length && best < wanted ; iter++) {
                run = HOST_SERVERS[iter] == null ? run + 1 : 0;
                if (run > best) {
                    best = run;
                    bestBase = iter + 1 - run;
                }
            }
            if (best == 0) {
                return 0;
            }
            for (int iter = 0 ; iter < best ; iter++) {
                HOST_SERVERS[bestBase + iter] = this;
            }
            hostBase = bestBase;
            hostClaim = best;
            hostHolders.set(1);
            if (ACTIVE_SERVER == null) {
                ACTIVE_SERVER = this;
            }
            return best;
        }
    }

    /// Starts one of this server's own threads, which keeps the hosts claimed until it
    /// ends and calls [#releaseHosts].
    private void startHolding(Thread thread) {
        hostHolders.incrementAndGet();
        boolean started = false;
        try {
            thread.start();
            started = true;
        } finally {
            if (!started) {
                releaseHosts();
            }
        }
    }

    /// Gives this server's hosts back once the last thread that uses them is gone. A
    /// stop() can return before that, with a handler still running, and a server that
    /// started on the same hosts meanwhile would be handed the old one's connections.
    private void releaseHosts() {
        if (hostHolders.decrementAndGet() != 0) {
            return;
        }
        synchronized (HOST_SERVERS) {
            for (int iter = 0 ; iter < hostClaim ; iter++) {
                HOST_SERVERS[hostBase + iter] = null;
            }
        }
    }

    /// The stopping server's part: another one runs the tasks that are nobody's from here
    /// on, and the hosts are free when their threads end.
    private void retireFromHosts() {
        if (hostClaim == 0) {
            return;
        }
        synchronized (HOST_SERVERS) {
            if (ACTIVE_SERVER == this) { //NOPMD CompareObjectsWithEquals - identity is the question
                HttpServer next = null;
                for (HttpServer other : HOST_SERVERS) {
                    if (other != null && other.running) {
                        next = other;
                        break;
                    }
                }
                ACTIVE_SERVER = next;
            }
        }
        releaseHosts();
    }

    /// Stops with a default drain window.
    public void stop() {
        stop(10000);
    }

    private void pump() {
        trace("reactor thread started");
        int[] ready = new int[READY_CAPACITY];
        int listenFd = listener.getFd();
        while (running) {
            int n;
            try {
                // A timeout rather than an infinite wait, so stop() is noticed even
                // when no connection ever arrives.
                n = reactor.await(ready, 250);
            } catch (IOException err) {
                if (running) {
                    System.err.println("reactor failed: " + err);
                }
                return;
            }
            if (n > 0) {
                trace("ready=" + n);
            }
            for (int iter = 0 ; iter < n ; iter++) {
                int fd = ready[iter];
                if (fd == listenFd) {
                    acceptAll();
                } else {
                    handOff(fd);
                }
            }
            sweepIdlePooledConnections();
        }
    }

    /// Closes parked pooled connections whose idle deadline has passed.
    ///
    /// On the reactor thread, which is the only one that parks them, and after the
    /// ready set has been dispatched so a descriptor that just became readable is
    /// never swept on the same turn. await() returns at least every 250ms, so this
    /// runs often enough without a timer of its own.
    private void sweepIdlePooledConnections() {
        // A descriptor whose close was deferred for a writer that had not left
        // yet. Swept here because both modes already run one of these
        // periodically, and neither needs a thread of its own to do it.
        sweepDeferredCloses();
        if (virtualThreads || pooledDeadlines.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        java.util.Iterator it =
                new ArrayList(pooledDeadlines.entrySet()).iterator();
        while (it.hasNext()) {
            Map.Entry entry = (Map.Entry) it.next();
            // Read once. The VM's entry is a view of the map's slot, so a worker that
            // removes the connection meanwhile empties it, and the exception ended the
            // reactor; and below it is empty because this method removed it.
            Object key = entry.getKey();
            Object at = entry.getValue();
            if (key == null || at == null || ((Long) at).longValue() > now) {
                continue;
            }
            int fd = ((Integer) key).intValue();
            synchronized (pooledDeadlines) {
                // Claimed only if it is still THIS deadline: since the snapshot
                // the connection may have been handed off and parked again with
                // a new one, and that connection is live, not expired.
                if (pooledDeadlines.get(key) != at) { //NOPMD CompareObjectsWithEquals - identity of the published deadline
                    continue;
                }
                pooledDeadlines.remove(key);
            }
            Object parked = webSockets.get(key);
            if (parked != null) {
                // An idle websocket, parked here between turns. It gets its
                // onClose, as it did when the worker's read timed out.
                trace("websocket idle deadline reached, closing fd=" + fd);
                expireParkedWebSocket(fd, (WebSocketSession) parked);
                continue;
            }
            final Conn partial = (Conn) parkedConns.remove(key);
            if (partial != null && partial.output == null
                    && (partial.available() > 0 || partial.collector != null)) {
                // A request started and never finished: it is owed the 408 the
                // worker-side head deadline sends, not a bare close.
                final int stalled = fd;
                reactor.remove(fd);
                // Counted from submission to the drop, as handOff counts its
                // work: stop() frees TLS sessions once nothing is outstanding,
                // and this task writes through partial.session.
                pendingWork.incrementAndGet();
                try {
                    workers.execute(new Runnable() {
                        @Override
                        public void run() {
                            activeRequests.incrementAndGet();
                            pendingWork.decrementAndGet();
                            try {
                                boolean body = partial.collector != null;
                                partial.discardBody();
                                writeStatusOnly(partial, 408, body
                                        ? "the request body did not arrive in time"
                                        : "the request head did not arrive in time");
                            } finally {
                                drop(stalled);
                                activeRequests.decrementAndGet();
                            }
                        }
                    });
                    continue;
                } catch (RuntimeException err) {
                    pendingWork.decrementAndGet();
                    // no worker to send it; fall through to the close
                }
            }
            if (partial != null) {
                partial.discardBody();
            }
            trace("idle deadline reached, dropping fd=" + fd);
            drop(fd);
        }
    }

    /// The server each of the process's virtual-thread hosts works for. A virtual thread's
    /// body is a C function and cannot carry a Java receiver, but it never leaves its host,
    /// so the host's number is enough to find the server; see [#serveVirtual].
    ///
    /// Written under its own lock, and before the thread that becomes the host starts. As
    /// long as the native table, CN1_VT_MAX_HOSTS.
    private static final HttpServer[] HOST_SERVERS = new HttpServer[1024];

    /// This server's part of HOST_SERVERS.
    private int hostBase;
    private int hostClaim;
    /// The threads that use it, and the server itself until it is stopped.
    private final java.util.concurrent.atomic.AtomicInteger hostHolders =
            new java.util.concurrent.atomic.AtomicInteger();

    /// The server that runs the background tasks no server owns: the first that started of
    /// those still running.
    private static volatile HttpServer ACTIVE_SERVER; //NOPMD AvoidUsingVolatile - published under HOST_SERVERS, read by any thread

    /// Background tasks waiting for a virtual thread, by the token its body asks with.
    private static final Map VIRTUAL_TASKS = new java.util.HashMap();
    private static long nextVirtualTask;
    /// Round-robin cursor over the hosts for new tasks.
    private static int nextTaskHost;

    /// Whether a background task handed to [#submitVirtualTask] would get a
    /// virtual thread: this build has them and a server is running on them.
    static boolean acceptsVirtualTasks() {
        HttpServer server = ACTIVE_SERVER;
        return server != null && server.running && server.vtHosts != null;
    }

    /// The tracer this server's requests report to, when it has one of its own.
    /// Rather than whichever tracer is installed process-wide -- which, with two
    /// servers, is the one that started last. Set by start() before any worker
    /// can accept.
    private volatile Tracer serverTracer; //NOPMD AvoidUsingVolatile - written before the workers start, read by every worker

    /// The server that runs the tasks no server owns, or null.
    static HttpServer activeServer() {
        return ACTIVE_SERVER;
    }

    /// Queues `task` on a host of `server`; false -- run it elsewhere -- when there is
    /// none, it is stopping, or it runs no virtual threads.
    ///
    /// The host is woken through its pipe and creates the virtual thread itself,
    /// because a virtual thread's VM state belongs to the host that runs it.
    static boolean submitVirtualTask(Runnable task, HttpServer server) {
        if (task == null || server == null || !server.running
                || server.vtHosts == null) {
            return false;
        }
        VtHost[] hosts = server.vtHosts;
        long token;
        VtHost host;
        synchronized (VIRTUAL_TASKS) {
            token = ++nextVirtualTask;
            VIRTUAL_TASKS.put(Long.valueOf(token), task);
            // Reduced to THIS server's hosts: the cursor is static and survives a
            // restart, and a server started again with fewer hosts indexed past
            // the end of its array with the old one's.
            int index = nextTaskHost % hosts.length;
            nextTaskHost = index + 1 >= hosts.length ? 0 : index + 1;
            host = hosts[index];
            if (host != null) {
                VIRTUAL_TASK_HOSTS.put(Long.valueOf(token), host);
            }
        }
        if (host == null) {
            takeVirtualTask(token);
            return false;
        }
        synchronized (host.inbox) {
            // Rechecked under the lock releaseTaskInbox takes: a shutdown that won
            // the race has already drained this inbox and closed its wake pipe,
            // and a token added after that would sit there with no host to run
            // it -- its executor's count stuck, its Future never done.
            if (host.inboxClosed) {
                takeVirtualTask(token);
                return false;
            }
            host.inbox.add(Long.valueOf(token));
            // Under the same lock that closes the pipe: released first, a
            // submitter paused here could write after the descriptor was closed
            // and its number reused -- the wake byte landing in another socket.
            if (host.wakeWrite >= 0) {
                Reactor.wake(host.wakeWrite);
            }
        }
        return true;
    }

    /// Ends the nap of virtual thread `handle` on `host` early, from any thread.
    /// A thread that is not napping there by the time the host looks is left
    /// alone, so a nudge is never more than a nap cut short. Its user rechecks
    /// what it waits for after every nap, which is what makes a nudge that
    /// arrives before the nap starts harmless: the host takes nudges only at the
    /// top of its loop, after the yielding thread has been moved to its naps.
    static void nudgeVirtualThread(VtHost host, long handle) {
        synchronized (host.inbox) {
            // Under the lock that closes the pipe, for submitVirtualTask's reason.
            if (host.inboxClosed) {
                return;
            }
            host.nudges.add(Long.valueOf(handle));
            if (host.wakeWrite >= 0) {
                Reactor.wake(host.wakeWrite);
            }
        }
    }

    /// Moves the nudged virtual threads that are napping on `me` back to its ring.
    private static void drainNudges(VtHost me) {
        // Read without the lock first: this runs on every turn of the host's
        // loop and is almost always empty, and a monitor per turn showed in the
        // request threads' profile. A nudge added just after this read is not
        // lost -- its sender wakes the host's reactor (nudge above), so the
        // loop comes round again and takes it then.
        if (me.nudges.isEmpty()) {
            return;
        }
        Long[] handles;
        synchronized (me.inbox) {
            if (me.nudges.isEmpty()) {
                return;
            }
            handles = (Long[]) me.nudges.toArray(new Long[me.nudges.size()]);
            me.nudges.clear();
        }
        for (Long handle : handles) {
            if (me.napping.remove(handle) != null) {
                me.ringAdd(handle.longValue());
            }
        }
    }

    /// At shutdown: the tasks still queued on a host go to a platform thread
    /// rather than being lost with it, and its wake pipe is closed.
    private static void releaseTaskInbox(VtHost host) {
        Long[] tokens;
        synchronized (host.inbox) {
            tokens = (Long[]) host.inbox.toArray(new Long[host.inbox.size()]);
            host.inbox.clear();
            host.inboxClosed = true;
            // Closed under the lock a submitter wakes the host under, so no wake
            // can be written between the close and the -1.
            if (host.wakeRead >= 0) {
                ServerSocket.closeFd(host.wakeRead);
                ServerSocket.closeFd(host.wakeWrite);
                host.wakeRead = -1;
                host.wakeWrite = -1;
            }
        }
        for (Long element : tokens) {
            Runnable task = takeVirtualTask(element.longValue());
            if (task != null) {
                TaskExecutor.fallBack(task);
            }
        }
    }

    /// The task a virtual thread's body runs, handed over once.
    static Runnable takeVirtualTask(long token) {
        synchronized (VIRTUAL_TASKS) {
            VIRTUAL_TASK_HOSTS.remove(Long.valueOf(token));
            return (Runnable) VIRTUAL_TASKS.remove(Long.valueOf(token));
        }
    }

    /// The host each queued virtual task was given to, by token.
    private static final Map VIRTUAL_TASK_HOSTS = new java.util.HashMap();
    /// The host running the calling virtual task, while it runs; see awaitTaskDrain.
    private static final ThreadLocal TASK_HOST = new ThreadLocal();

    /// Runs the virtual task queued under `token`, on the virtual thread made
    /// for it, remembering its host: a stop() it calls must not wait for that
    /// host's drain, which cannot start until the stop returns.
    static void runVirtualTask(long token) {
        Runnable task;
        Object host;
        synchronized (VIRTUAL_TASKS) {
            host = VIRTUAL_TASK_HOSTS.remove(Long.valueOf(token));
            task = (Runnable) VIRTUAL_TASKS.remove(Long.valueOf(token));
        }
        if (task == null) {
            return;
        }
        TASK_HOST.set(host);
        boolean before = VirtualThread.isSliced();
        VirtualThread.sliced(true);
        try {
            task.run();
        } finally {
            VirtualThread.sliced(before);
            TASK_HOST.set(null);
        }
    }

    /// Gives the tasks queued on `me` their virtual threads and puts them on
    /// the run ring. A task that cannot have one -- no stack to be had -- goes to
    /// a platform thread instead: it is not the task's fault, and this host must
    /// not run it inline, where a long task would stall every connection it owns.
    private void drainTaskInbox(VtHost me) {
        Long[] tokens;
        synchronized (me.inbox) {
            if (me.inbox.isEmpty()) {
                return;
            }
            tokens = (Long[]) me.inbox.toArray(new Long[me.inbox.size()]);
            me.inbox.clear();
        }
        for (Long element : tokens) {
            long token = element.longValue();
            Runnable queued;
            synchronized (VIRTUAL_TASKS) {
                queued = (Runnable) VIRTUAL_TASKS.get(Long.valueOf(token));
            }
            long handle = VirtualThread.createTask(token, vtStackBytes);
            if (handle != 0 && queued != null) {
                // Kept so a task abandoned at shutdown can still be told.
                me.tasks.put(Long.valueOf(handle), queued);
            }
            if (handle != 0) {
                me.taskTokens.put(Long.valueOf(handle), element);
            }
            if (handle == 0) {
                Runnable task = takeVirtualTask(token);
                if (task != null) {
                    TaskExecutor.fallBack(task);
                }
                continue;
            }
            me.ringAdd(handle);
        }
    }

    /// Gives a task's virtual thread its turn. A task has no descriptor, so every
    /// answer but FINISHED puts it back on the ring: a yield -- which the VM
    /// reports as parked-on-I/O when nothing says otherwise -- would otherwise
    /// leave it waiting on a poller that will never report it.
    private void advanceTask(VtHost me, long handle) {
        int state = VirtualThread.resume(handle);
        if (state == VirtualThread.FINISHED) {
            me.tasks.remove(Long.valueOf(handle));
            me.taskTokens.remove(Long.valueOf(handle));
            VirtualThread.free(handle);
            return;
        }
        if (state == VirtualThread.WAITING) {
            parkWaiter(me, handle, true);
            return;
        }
        ringOrNap(me, handle);
    }

    // Scheduler deadlines use elapsed time, including naps requested by native
    // process polling. A wall-clock correction must not extend a relative wait.
    private static final long SCHEDULER_START_NANOS = System.nanoTime();

    private static long schedulerMillis() {
        // Reserve zero for an unlimited descriptor wait, even at startup.
        return (System.nanoTime() - SCHEDULER_START_NANOS) / 1000000L + 1;
    }

    private static long schedulerDeadline(long timeout) {
        if (timeout < 0) {
            return 0;
        }
        long now = schedulerMillis();
        return timeout > Long.MAX_VALUE - now ? Long.MAX_VALUE : now + timeout;
    }

    /// Parks a virtual thread that answered WAITING: its outbound descriptors go
    /// on this host's poller, and it comes back to the ring when one is ready or
    /// its timeout runs out. Until then this host runs everybody else -- which is
    /// the whole point: a slow database query or HTTP call used to hold the host
    /// inside recv(), and there is one host per core.
    ///
    /// A wait with no descriptors is a wait on the timeout alone -- libcurl
    /// between retries -- and is a nap.
    private static void parkWaiter(VtHost me, long handle, boolean task) {
        int count = VirtualThread.waitCount(handle);
        long timeout = VirtualThread.waitTimeout(handle);
        long deadline = schedulerDeadline(timeout);
        if (count == 0) {
            if (deadline == 0) {
                me.ringAdd(handle);
            } else {
                me.napping.put(Long.valueOf(handle), Long.valueOf(deadline));
            }
            return;
        }
        for (int iter = 0 ; iter < count ; iter++) {
            int fd = VirtualThread.waitDescriptor(handle, iter);
            try {
                me.poller.add(fd, VirtualThread.waitEvents(handle, iter));
            } catch (IOException err) {
                // Cannot be watched: undo what was registered and let it run. It
                // re-tests its descriptor with a zero-time poll when resumed, so
                // it sees a real error for itself rather than hanging here.
                for (int undo = 0 ; undo < iter ; undo++) {
                    int registered = VirtualThread.waitDescriptor(handle, undo);
                    me.poller.remove(registered);
                    me.setWaiter(registered, 0);
                }
                me.ringAdd(handle);
                return;
            }
            me.setWaiter(fd, handle);
        }
        me.addWaiter(handle, deadline, task);
    }

    /// Ends the wait of the virtual thread at `index`: its descriptors come off
    /// the poller BEFORE it runs, so none is ever registered while the virtual
    /// thread could close it, and it goes back on the ring. Any of its other
    /// descriptors still waiting in `ready` from this same poll are blanked, or
    /// the loop would take one for a new connection.
    private static void wakeWaiterAt(VtHost me, int index, int[] ready, int from, int n) {
        long handle = me.waiters[index];
        int count = VirtualThread.waitCount(handle);
        for (int iter = 0 ; iter < count ; iter++) {
            int fd = VirtualThread.waitDescriptor(handle, iter);
            me.poller.remove(fd);
            me.setWaiter(fd, 0);
            for (int later = from ; later < n ; later++) {
                if (ready[later] == fd) {
                    ready[later] = -1;
                }
            }
        }
        me.removeWaiterAt(index);
        me.ringAdd(handle);
    }

    /// Wakes the waiters whose timeout has run out by `now` -- the call they are
    /// in fails with its ordinary deadline error -- and answers the earliest
    /// deadline still ahead, or Long.MAX_VALUE for none.
    private static long wakeExpiredWaiters(VtHost me, long now) {
        long earliest = Long.MAX_VALUE;
        int iter = 0;
        while (iter < me.waiterCount) {
            long at = me.waiterDeadlines[iter];
            if (at != 0 && at <= now) {
                // Swapped with the last, so the same index is looked at again.
                wakeWaiterAt(me, iter, null, 0, 0);
                continue;
            }
            if (at != 0 && at < earliest) {
                earliest = at;
            }
            iter++;
        }
        return earliest;
    }

    /// For a stopping host, which no longer runs its poll loop but still owes its
    /// background tasks their finish: waits up to `timeoutMillis` for a waiting
    /// TASK's descriptor and wakes it. Connection waiters are left where they
    /// are -- stop() reclaims those, and from another thread. Any other
    /// descriptor that reports is taken off the poller, since nothing will serve
    /// it now and a level-triggered set would report it on every call.
    private static void pumpTaskWaiters(VtHost me, int timeoutMillis) {
        int[] ready = new int[READY_CAPACITY];
        int n;
        try {
            n = me.poller.await(ready, timeoutMillis);
        } catch (IOException err) {
            n = 0;
        }
        for (int iter = 0 ; iter < n ; iter++) {
            int fd = ready[iter];
            if (fd < 0) {
                continue;
            }
            if (fd == me.wakeRead) {
                Reactor.drainWake(fd);
                continue;
            }
            int index = me.waiterIndex(me.waiterFor(fd));
            if (index >= 0 && me.waiterIsTask[index]) {
                wakeWaiterAt(me, index, ready, iter + 1, n);
            } else if (index < 0) {
                me.poller.remove(fd);
                me.setArmed(fd, false);
            }
        }
        long now = schedulerMillis();
        int iter = 0;
        while (iter < me.waiterCount) {
            long at = me.waiterDeadlines[iter];
            if (me.waiterIsTask[iter] && at != 0 && at <= now) {
                wakeWaiterAt(me, iter, null, 0, 0);
                continue;
            }
            iter++;
        }
    }

    /// Naps a virtual thread asked for, by handle, until when. Written by the
    /// virtual thread just before it yields and read by its host just after,
    /// on the same OS thread; a map because every host shares it.
    private static final java.util.HashMap NAP_REQUESTS = new java.util.HashMap();

    /// Yields the calling virtual thread until `untilMillis`, or thereabouts:
    /// its host leaves it off the run ring until then. A plain yield when the
    /// caller is not a virtual thread. For waiters -- an @Async Future polled
    /// from a handler -- that would otherwise be resumed again immediately.
    static void napUntil(long untilMillis) {
        long self = VirtualThread.current();
        if (self != 0) {
            synchronized (NAP_REQUESTS) {
                // Convert the wall-clock API once, before yielding. Both sources
                // of naps then use the same monotonic scheduler clock.
                long wallNow = System.currentTimeMillis();
                long remaining = untilMillis <= wallNow ? 0 : untilMillis - wallNow;
                NAP_REQUESTS.put(Long.valueOf(self), Long.valueOf(schedulerDeadline(Math.max(0, remaining))));
            }
        }
        VirtualThread.yieldNow();
    }

    /// [#napUntil] for Object.wait's nap on a virtual thread, reached from native
    /// code only (which also keeps it from being dead-code eliminated). It must
    /// not throw: the wait has released its monitor and takes it back after this
    /// returns, and an exception escaping here would leave the caller's
    /// synchronized block exiting a monitor it no longer owns. A failed nap is a
    /// plain yield instead -- the wait looks again sooner, nothing else changes.
    static void napUntilQuietly(long untilMillis) {
        try {
            napUntil(untilMillis);
        } catch (Throwable err) {
            VirtualThread.yieldNow();
        }
    }

    /// Puts a virtual thread that yielded back on the ring -- or, when it asked
    /// to nap and the time is still ahead, on this host's nap table instead.
    private void ringOrNap(VtHost me, long handle) {
        Long until;
        synchronized (NAP_REQUESTS) {
            until = (Long) NAP_REQUESTS.remove(Long.valueOf(handle));
        }
        if (until != null && until.longValue() > schedulerMillis()) {
            me.napping.put(Long.valueOf(handle), until);
            return;
        }
        me.ringAdd(handle);
    }

    /// Moves the naps due by `now` back to the ring; answers the earliest
    /// still ahead, or Long.MAX_VALUE for none.
    private static long wakeNappers(VtHost me, long now) {
        if (me.napping.isEmpty()) {
            return Long.MAX_VALUE;
        }
        long earliest = Long.MAX_VALUE;
        java.util.Iterator it = me.napping.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry e = (Map.Entry) it.next();
            long until = ((Long) e.getValue()).longValue();
            if (until <= now) {
                // An entry is no longer valid after iterator.remove(); the
                // native HashMap clears its key when the slot is removed.
                long handle = ((Long) e.getKey()).longValue();
                it.remove();
                me.ringAdd(handle);
            } else if (until < earliest) {
                earliest = until;
            }
        }
        return earliest;
    }

    /// What a connection's virtual thread runs. Reached from native code only,
    /// which is also what keeps it from being dead-code eliminated.
    ///
    /// Deliberately just serve(): the existing connection handling, written in
    /// the blocking style, unchanged. That it now runs on a virtual thread is
    /// invisible to it, which is the property that makes virtual threads worth
    /// having rather than a rewrite into callbacks.
    static void serveVirtual(int host, int fd) {
        HttpServer server = host < 0 ? null : HOST_SERVERS[host];
        if (server == null) {
            ServerSocket.closeFd(fd);
            return;
        }
        server.serve(fd);
    }

    /// One host thread's private world: its poller, its connections, its virtual
    /// threads, its run queue.
    ///
    /// NOTHING here is shared, and that is the point. A virtual thread runs on
    /// the host that accepted its connection and on no other, for its whole life.
    ///
    /// WHY AFFINITY IS NOT A TUNING CHOICE. The VM keeps real state per OS
    /// THREAD: the BiBOP allocator's current page (`bibopCurrent`), the pacing
    /// claim (`cn1MyPacingClaim`), the mark buffer, `cn1TlsSelf`, and this
    /// backend's own zero-copy read buffer. A virtual thread that parks on one
    /// host and resumes on another continues against a different thread's copy of
    /// all of it. The first version had no affinity and crashed as soon as the
    /// collector's backpressure started parking virtual threads mid-allocation.
    ///
    /// Auditing each of those for migration-safety would be a list that grows
    /// every time somebody adds a __thread; pinning the virtual thread to its
    /// host makes every one of them correct by construction, including the ones
    /// nobody has written yet.
    static final class VtHost {
        final Reactor poller;

        /// The connection whose request currently lives in this host's zero-copy
        /// read buffer, or null.
        ///
        /// That buffer is per HOST, not per connection, so the next read by ANY
        /// virtual thread on the host overwrites it. advance() sees to the
        /// buffer of a connection that stops mid-request, but that depends on
        /// finding the connection again by descriptor after the switch, and a
        /// pipelined pair still came back "400 duplicate Host header" on CI: the
        /// second request parsed out of bytes another connection's read had
        /// written. Rather than close one more switch path, the READER evicts:
        /// before a zero-copy read, a different connection still borrowing the
        /// buffer keeps it, and the host takes another (Conn.evictOtherBorrower).
        /// That holds however the switch happened, and costs only on a real overlap.
        /// Only the host's own virtual threads touch it, so it needs no lock.
        Conn borrower;

        /// A response sink a connection on this host outgrew the idle limit with,
        /// handed back when it went idle so the next large JSON answer on this
        /// host renders into it instead of regrowing one from 512 bytes by
        /// doubling. Dropping it per connection (the earlier behaviour) made a
        /// 30-150 KB answer allocate twice its size per request, which is what the
        /// collector paces on. One per host thread bounds what this keeps; only
        /// this host's connections, which run on its thread, touch it.
        ByteSink spareBodySink;

        /// Virtual threads ready to run, as a preallocated ring of raw handles.
        ///
        /// NOT a LinkedList of boxed Longs, and this is the single most important
        /// line in the scheduler. That version allocated twice per yield -- the
        /// box and the list node -- ON THE HOST THREAD, and a host thread has no
        /// virtual thread to hand back when the collector's backpressure stops it:
        /// it just sleeps. Caught with a debugger, the accepting host was sitting
        /// in cn1PacingPark underneath LinkedList.addLast underneath advance(),
        /// which is this queue. Nothing was accepted after that, and the failure
        /// amplifies itself -- the more the collector is behind, the more the
        /// scheduler allocates trying to cope.
        ///
        /// A scheduler's hot path must not allocate, or it becomes a customer of
        /// the very backpressure it is supposed to be relieving.
        long[] ring = new long[256];
        int ringHead = 0;
        int ringCount = 0;

        /// Tokens of background tasks other threads handed to this host. The one
        /// piece of a host that another thread writes, so it is locked; the host
        /// takes the whole list at once, at the top of its loop.
        final ArrayList inbox = new ArrayList();
        /// The wake pipe polled with the connections, or -1 where there is none.
        int wakeRead = -1;
        int wakeWrite = -1;

        boolean ringEmpty() {
            return ringCount == 0;
        }

        /// Set, under the inbox lock, once a stopping host has finished its tasks.
        boolean tasksDrained;
        /// While stopping, both under `inbox`: whether this host has closed its idle
        /// connections, and how many it is still answering.
        boolean settled;
        int beingServed;
        /// While stopping, this host's alone: whether it has polled once since, and
        /// whether abandonUnstartedTasks has run.
        boolean lastLook;
        boolean tasksAbandoned;

        /// Connections accepted for this host that it has not looked at yet; under the
        /// inbox lock. Handed over here and not written into the tables below, which
        /// are the host's own. See takeFresh.
        final ArrayList fresh = new ArrayList();

        /// Handles of napping virtual threads another thread asked to wake early;
        /// under the inbox lock, like the inbox. See nudgeVirtualThread.
        final ArrayList nudges = new ArrayList();

        /// Set, under the inbox lock, once shutdown has drained it for good.
        boolean inboxClosed;

        /// The task each background virtual thread on this host runs, by handle.
        /// Touched only by the host thread.
        final java.util.HashMap tasks = new java.util.HashMap();
        /// Each task handle's token in VIRTUAL_TASKS. A task abandoned before its
        /// first turn never reached Tasks.runVirtual, which is what removes it,
        /// so the abandon has to -- or the static map keeps the task, its
        /// arguments and the beans it captured for the life of the process.
        final java.util.HashMap taskTokens = new java.util.HashMap();
        /// Virtual threads napping until a time, by handle, OFF the run ring: a
        /// waiter that is resumed again at once only to find nothing done yet
        /// keeps its host polling with a zero timeout, one core busy for as long
        /// as it waits. Touched only by the host thread.
        final java.util.HashMap napping = new java.util.HashMap();

        /// Virtual threads parked on an OUTBOUND descriptor -- a database socket,
        /// a TLS peer, libcurl's -- by that descriptor. Registered with this
        /// host's poller only for as long as the wait lasts, so an entry here and
        /// a registration there always come and go together. Touched only by the
        /// host thread.
        long[] waiterByFd = new long[64];
        /// The waiting virtual threads themselves, with when each stops waiting
        /// (0 for never) and whether it is a background task rather than a
        /// connection -- recorded at park time, because a stopping server frees
        /// connection handles from another thread and asking a freed one is a
        /// use-after-free. Unordered; removal swaps in the last entry.
        long[] waiters = new long[16];
        long[] waiterDeadlines = new long[16];
        boolean[] waiterIsTask = new boolean[16];
        int waiterCount;

        long waiterFor(int fd) {
            return fd >= 0 && fd < waiterByFd.length ? waiterByFd[fd] : 0;
        }

        void setWaiter(int fd, long handle) {
            if (fd < 0) {
                return;
            }
            if (fd >= waiterByFd.length) {
                int size = waiterByFd.length;
                while (size <= fd) {
                    size = size * 2;
                }
                long[] grown = new long[size];
                System.arraycopy(waiterByFd, 0, grown, 0, waiterByFd.length);
                waiterByFd = grown;
            }
            waiterByFd[fd] = handle;
        }

        void addWaiter(long handle, long deadline, boolean task) {
            if (waiterCount == waiters.length) {
                int size = waiters.length * 2;
                long[] grownWaiters = new long[size];
                long[] grownDeadlines = new long[size];
                boolean[] grownTasks = new boolean[size];
                System.arraycopy(waiters, 0, grownWaiters, 0, waiterCount);
                System.arraycopy(waiterDeadlines, 0, grownDeadlines, 0, waiterCount);
                System.arraycopy(waiterIsTask, 0, grownTasks, 0, waiterCount);
                waiters = grownWaiters;
                waiterDeadlines = grownDeadlines;
                waiterIsTask = grownTasks;
            }
            waiters[waiterCount] = handle;
            waiterDeadlines[waiterCount] = deadline;
            waiterIsTask[waiterCount] = task;
            waiterCount++;
        }

        void removeWaiterAt(int index) {
            waiterCount--;
            waiters[index] = waiters[waiterCount];
            waiterDeadlines[index] = waiterDeadlines[waiterCount];
            waiterIsTask[index] = waiterIsTask[waiterCount];
            waiters[waiterCount] = 0;
        }

        int waiterIndex(long handle) {
            for (int iter = 0 ; iter < waiterCount ; iter++) {
                if (waiters[iter] == handle) {
                    return iter;
                }
            }
            return -1;
        }

        int taskWaiters() {
            int count = 0;
            for (int iter = 0 ; iter < waiterCount ; iter++) {
                if (waiterIsTask[iter]) {
                    count++;
                }
            }
            return count;
        }

        boolean hasQueuedTasks() {
            synchronized (inbox) {
                return !inbox.isEmpty();
            }
        }

        void ringAdd(long handle) {
            if (ringCount == ring.length) {
                // Growth allocates, which is why the ring starts big enough that
                // it does not happen in steady state: it is bounded by how many
                // virtual threads can be mid-yield at once on ONE host.
                long[] grown = new long[ring.length * 2];
                for (int iter = 0 ; iter < ringCount ; iter++) {
                    grown[iter] = ring[(ringHead + iter) % ring.length];
                }
                ring = grown;
                ringHead = 0;
            }
            ring[(ringHead + ringCount) % ring.length] = handle;
            ringCount++;
        }

        /// Head first, and NOT the FILO order fasthttp uses.
        ///
        /// fasthttp hands a new connection to its most recently released worker --
        /// "such a scheme keeps CPU caches hot" -- and the same idea looks like it
        /// should apply here. It does not, because it is not the same queue.
        /// fasthttp is choosing among IDLE, INTERCHANGEABLE workers, where nothing
        /// can starve: whichever it picks, every connection still has a worker.
        /// This queue holds PENDING RUNNABLE CONTEXTS, and the order decides
        /// whether a connection runs at all -- work keeps arriving at the tail, so
        /// taking from the tail lets the head sit.
        ///
        /// Measured rather than reasoned, tail-first against head-first, two reps
        /// at each of 64 and 256 connections:
        ///
        /// 64  conns   head-first 277152/176814 rps, 1.48/1.39 cores
        /// tail-first  92603/ 73980 rps, 0.56/0.55 cores
        /// 256 conns   head-first 274451/270569 rps, 1.52/1.51 cores
        /// tail-first 131821/120500 rps, 0.81/0.74 cores
        ///
        /// Tail-first costs two thirds of the throughput and half the machine,
        /// four readings out of four. Its p99 looks better only because it is
        /// serving a third of the traffic. Do not re-import this from fasthttp
        /// without re-reading which queue it applies to.
        long ringTake() {
            if (ringCount == 0) {
                return 0;
            }
            long handle = ring[ringHead];
            ringHead = (ringHead + 1) % ring.length;
            ringCount--;
            return handle;
        }
        /// Descriptor to virtual-thread handle. Only this host touches it.
        long[] vtByFd = new long[1024];

        /// Descriptor to the connection being served on it, for the borrow check in
        /// advance().
        ///
        /// Host-private for the same reason vtByFd is, and written from the virtual
        /// thread that serves the descriptor -- which runs on THIS host thread, so
        /// the write and the read in advance() are the same thread and no
        /// publication is involved. A server-wide table indexed by fd could not say
        /// that: the accept loop grows it from another thread.
        Conn[] connByFd = new Conn[1024];

        /// Whether each descriptor is currently registered with this host's poller.
        ///
        /// Without ONESHOT the kernel no longer disarms on delivery, so this is the
        /// only record of it. Only the owning host reads or writes it, which is the
        /// same single-writer rule the tables beside it follow.
        boolean[] armedByFd = new boolean[1024];
        /// Connections whose virtual thread has handed them back to the poller as
        /// its last act and is about to finish; see armConnection. Same owner rule.
        boolean[] rearmByFd = new boolean[1024];
        /// Which descriptors are websockets rather than HTTP connections.
        ///
        /// advance() arms SOCKET_TIMEOUT_MILLIS on every park, which is right for a
        /// half-sent request and fatal for a websocket: a connection idle for more
        /// than fifteen seconds was closed by sweepDeadlines while both peers still
        /// believed it was open. Measured against the browser screenshot suite,
        /// which delivered 31 of 181 images before the client's socket went away
        /// with no error on either side.
        boolean[] webSocketByFd = new boolean[1024];

        /// When each parked connection stops being worth waiting for, or 0.
        ///
        /// A parked virtual thread is resumed only when its descriptor becomes
        /// readable, so a client that connects, sends half a request and then goes
        /// quiet is never resumed and never shed: the connection lives for ever
        /// and holds a virtual thread and its stacks. That is slowloris, and
        /// BackendHttpIntegrationTest.shedsIdleConnections tests for it. The
        /// dispatching path inherits the behaviour from the socket deadline; this
        /// path has to enforce it, because nothing else will.
        long[] deadlineByFd = new long[1024];

        /// When this host last swept, so a busy one still sheds stale work.
        long lastSweep;

        VtHost(Reactor poller) {
            this.poller = poller;
        }

        long handleFor(int fd) {
            // fd >= 0 too: the host loop reads this for a ready[] slot that
            // wakeWaiterAt blanked to -1, and vtByFd[-1] killed the host.
            return fd >= 0 && fd < vtByFd.length ? vtByFd[fd] : 0;
        }

        /// Makes room for this descriptor in all three tables.
        ///
        /// Every writer calls it, not just setHandle. The tables start at 1024
        /// and a process serving the advertised connection ceiling opens numbers
        /// far past that, so a write that only bounds-CHECKED was a write that
        /// silently did nothing: an accepted connection above 1024 recorded no
        /// deadline, and a client that then sent nothing was never swept, because
        /// the growth happened in setHandle and setHandle only runs once the
        /// connection has spoken. Silence was the one case it had to cover.
        void ensureCapacity(int fd) {
            if (fd < vtByFd.length) {
                return;
            }
            int size = vtByFd.length;
            while (size <= fd) {
                size = size * 2;
            }
            long[] grown = new long[size];
            System.arraycopy(vtByFd, 0, grown, 0, vtByFd.length);
            vtByFd = grown;
            long[] grownDeadlines = new long[size];
            System.arraycopy(deadlineByFd, 0, grownDeadlines, 0, deadlineByFd.length);
            deadlineByFd = grownDeadlines;
            boolean[] grownArmed = new boolean[size];
            System.arraycopy(armedByFd, 0, grownArmed, 0, armedByFd.length);
            armedByFd = grownArmed;
            boolean[] grownRearm = new boolean[size];
            System.arraycopy(rearmByFd, 0, grownRearm, 0, rearmByFd.length);
            rearmByFd = grownRearm;
            boolean[] grownWebSockets = new boolean[size];
            System.arraycopy(webSocketByFd, 0, grownWebSockets, 0, webSocketByFd.length);
            webSocketByFd = grownWebSockets;
            Conn[] grownConns = new Conn[size];
            System.arraycopy(connByFd, 0, grownConns, 0, connByFd.length);
            connByFd = grownConns;
        }

        void setConn(int fd, Conn conn) {
            if (fd < 0) {
                return;
            }
            ensureCapacity(fd);
            connByFd[fd] = conn;
            if (conn != null) {
                conn.host = this;
            }
        }

        Conn connOf(int fd) {
            return fd >= 0 && fd < connByFd.length ? connByFd[fd] : null;
        }

        /// Drop the handle slot for a virtual thread that has just finished, but only
        /// if the slot still names it.
        ///
        /// A connection closes itself -- drop() runs inside the virtual thread, before
        /// it returns here -- so by the time this is reached the kernel may already
        /// have handed the descriptor NUMBER to a connection accepted since. Host 0
        /// accepts while every other host runs its own virtual threads, so that new
        /// connection can be arriving on this very host, in these very arrays. Clearing
        /// unconditionally then throws away the new connection's handle rather than the
        /// finished one's.
        void releaseHandle(int fd, long handle) {
            if (fd >= 0 && fd < vtByFd.length && vtByFd[fd] == handle) {
                vtByFd[fd] = 0;
            }
        }

        /// Descriptors whose connection is over while its virtual thread is not. Under
        /// this host's lock: another thread can end a websocket.
        private boolean[] leftByFd = new boolean[0];

        /// Shuts `fd` down and leaves the closing to whoever frees its virtual thread.
        /// False when it has none, and the caller closes it. Both under the lock: once
        /// left it can be closed at any moment, and the number be another connection's.
        /// Only the sending half with `outputOnly`: the other one makes the kernel answer
        /// what still arrives with a reset. See LingeringClose.
        synchronized boolean leave(int fd, boolean outputOnly) {
            if (handleFor(fd) == 0) {
                return false;
            }
            if (fd >= leftByFd.length) {
                boolean[] grown = new boolean[Math.max(fd + 1, leftByFd.length * 2)];
                System.arraycopy(leftByFd, 0, grown, 0, leftByFd.length);
                leftByFd = grown;
            }
            leftByFd[fd] = true;
            if (outputOnly) {
                ServerSocket.shutdownOutput(fd);
            } else {
                ServerSocket.shutdown(fd);
            }
            return true;
        }

        /// Whether `fd` was left, once. Asked after its handle was cleared.
        synchronized boolean takeLeft(int fd) {
            boolean left = fd < leftByFd.length && leftByFd[fd];
            if (left) {
                leftByFd[fd] = false;
            }
            return left;
        }

        /// Forget everything this host knows about a descriptor, EXCEPT the handle.
        ///
        /// Called from drop() while the descriptor is still open, which is what makes
        /// it safe: the number cannot be reused until close(2), so these slots are
        /// certainly still this connection's. The handle is left because the virtual
        /// thread that owns it is usually the caller -- it is still running on that
        /// stack, and freeing it here would be a use-after-free. advance() releases it
        /// when the thread actually finishes.
        void forget(int fd) {
            if (fd < 0 || fd >= deadlineByFd.length) {
                return;
            }
            deadlineByFd[fd] = 0;
            connByFd[fd] = null;
            armedByFd[fd] = false;
            rearmByFd[fd] = false;
            webSocketByFd[fd] = false;
        }

        void setHandle(int fd, long handle) {
            if (fd < 0) {
                return;
            }
            ensureCapacity(fd);
            vtByFd[fd] = handle;
            if (handle == 0) {
                deadlineByFd[fd] = 0;
                connByFd[fd] = null;
                // The descriptor is being closed, and close() takes it out of the
                // epoll set on its own. Clearing here keeps the flag from claiming
                // a registration that the next connection to reuse this number
                // would not have.
                armedByFd[fd] = false;
                rearmByFd[fd] = false;
                // Same reason: the next connection on this number is HTTP until it
                // says otherwise, and inheriting this flag would give it a
                // websocket's idle allowance.
                webSocketByFd[fd] = false;
            }
        }

        void setDeadline(int fd, long at) {
            if (fd < 0) {
                return;
            }
            ensureCapacity(fd);
            deadlineByFd[fd] = at;
        }

        void setWebSocket(int fd, boolean value) {
            if (fd >= 0) {
                ensureCapacity(fd);
                webSocketByFd[fd] = value;
            }
        }

        boolean isWebSocket(int fd) {
            return fd >= 0 && fd < webSocketByFd.length && webSocketByFd[fd];
        }

        boolean isArmed(int fd) {
            return fd >= 0 && fd < armedByFd.length && armedByFd[fd];
        }

        void setArmed(int fd, boolean armed) {
            if (fd >= 0) {
                ensureCapacity(fd);
                armedByFd[fd] = armed;
            }
        }

        void setRearm(int fd) {
            if (fd >= 0) {
                ensureCapacity(fd);
                rearmByFd[fd] = true;
            }
        }

        /// Answers and clears the request setRearm left.
        boolean takeRearm(int fd) {
            if (fd < 0 || fd >= rearmByFd.length || !rearmByFd[fd]) {
                return false;
            }
            rearmByFd[fd] = false;
            return true;
        }
    }

    private VtHost[] vtHosts;

    /// Which host owns each descriptor, so a connection can be re-armed on the
    /// poller it actually lives in.
    ///
    /// Written only under acceptLock, and read only
    /// by the owning host -- which cannot learn the descriptor exists until the
    /// registration syscall below has already happened, so the write is published
    /// before any reader can reach it.
    private int[] vtOwnerByFd = new int[1024];

    /// Round-robin cursor for handing new connections out. Under acceptLock.
    private int nextVtHost;

    private void setVtOwner(int fd, int host) {
        if (fd < 0) {
            return;
        }
        if (fd >= vtOwnerByFd.length) {
            int size = vtOwnerByFd.length;
            while (size <= fd) {
                size = size * 2;
            }
            int[] grown = new int[size];
            System.arraycopy(vtOwnerByFd, 0, grown, 0, vtOwnerByFd.length);
            vtOwnerByFd = grown;
        }
        vtOwnerByFd[fd] = host;
    }

    private VtHost ownerOf(int fd) {
        int index = fd >= 0 && fd < vtOwnerByFd.length ? vtOwnerByFd[fd] : 0;
        if (index < 0 || index >= vtHosts.length) {
            index = 0;
        }
        return vtHosts[index];
    }

    /// The longest a stopping host sleeps in its poll: stop() waits for what the host
    /// reports between two polls.
    private static final int STOPPING_POLL_MILLIS = 20;

    /// Until when a stopping host keeps running its background tasks.
    private volatile long taskDrainDeadline; //NOPMD AvoidUsingVolatile - set by stop(), read by every host thread

    /// What a stopping host does between two turns of its loop. True once it may end.
    ///
    /// The loop itself goes on, exactly as it ran before: requests being answered,
    /// background tasks, naps, database calls and slow clients all still depend on it.
    /// It used to end here, and the drain that followed resumed the tasks alone -- so a
    /// request that was asleep or waiting for its database when the server was told to
    /// stop never got another turn, and its client got a closed connection.
    private boolean settleStoppingHost(VtHost me) {
        if (!me.lastLook) {
            // One more poll first: a request that arrived before the stop is served.
            me.lastLook = true;
            return false;
        }
        boolean mayEnd = hostsMayEnd;   // read first: nothing is delivered once it is set
        takeFresh(me);
        int serving = closeIdleConnections(me);
        if (!me.taskTokens.isEmpty() && System.currentTimeMillis() >= taskDrainDeadline) {
            abandonUnstartedTasks(me);
        }
        boolean tasksLeft = !me.taskTokens.isEmpty() || me.hasQueuedTasks();
        synchronized (me.inbox) {
            me.settled = true;
            me.beingServed = serving;
            if (!tasksLeft || System.currentTimeMillis() >= taskDrainDeadline) {
                me.tasksDrained = true;
            }
        }
        return mayEnd && serving == 0 && !tasksLeft;
    }

    /// Closes this host's connections that have nothing to finish, and counts the
    /// ones that have. On the host, which is the only thread that can tell that a
    /// virtual thread is parked and that nothing is about to resume it.
    ///
    /// A websocket waiting for its peer, and an HTTP/2 connection between turns, are
    /// neither closed nor counted: a goodbye, or a response held back by the peer's
    /// window, may still be going out. stop() ends those after the drain.
    private int closeIdleConnections(VtHost me) {
        int serving = 0;
        for (int fd = 0 ; fd < me.vtByFd.length ; fd++) {
            long handle = me.handleFor(fd);
            // On the poller, and since this host is running this it is not running a
            // connection: a virtual thread here is parked on its own socket. One that
            // yielded, naps or waits for a database is off the poller; see advance().
            boolean armed = me.isArmed(fd);
            if (handle == 0) {
                if (armed && !http2Sessions.containsKey(Integer.valueOf(fd))) {
                    drop(fd);           // accepted, and never said anything
                }
                continue;
            }
            if (!armed) {
                serving++;
                continue;
            }
            if (me.isWebSocket(fd)) {
                continue;
            }
            Conn conn = me.connOf(fd);
            if (conn != null && conn.awaitingRequest) {
                me.setHandle(fd, 0);
                VirtualThread.free(handle);
                if (!closeLeft(me, fd)) {
                    drop(fd);
                }
            } else {
                serving++;              // in the middle of reading a request
            }
        }
        return serving;
    }

    /// Drops the background tasks of a stopping host that never got their first turn.
    ///
    /// A task that never had it has no frames: its stack is freed and its Future
    /// failed. One that STARTED is never freed -- free() does not unwind, so its
    /// finally blocks and monitor exits would never run, and a lock it holds would
    /// stay owned by a thread that no longer exists. It goes on running past the
    /// deadline instead, as a platform task that overruns does; the drain is over
    /// for the rest of the stop either way.
    private void abandonUnstartedTasks(VtHost me) {
        if (me.tasksAbandoned) {
            return;
        }
        me.tasksAbandoned = true;
        int abandoned = 0;
        int left = me.ringCount;
        while (left-- > 0 && !me.ringEmpty()) {
            long handle = me.ringTake();
            Long token = VirtualThread.descriptorOf(handle) >= 0 ? null
                    : (Long) me.taskTokens.get(Long.valueOf(handle));
            // Present only until runVirtual takes it on the task's first turn.
            Runnable unstarted = token == null ? null : takeVirtualTask(token.longValue());
            if (unstarted == null) {
                me.ringAdd(handle);
                continue;
            }
            Runnable task = (Runnable) me.tasks.remove(Long.valueOf(handle));
            me.taskTokens.remove(Long.valueOf(handle));
            VirtualThread.free(handle);
            TaskExecutor.abandoned(task != null ? task : unstarted);
            abandoned++;
        }
        if (abandoned > 0) {
            System.err.println(abandoned + " background task(s) on virtual threads did "
                    + "not start within the shutdown window and were dropped");
        }
        if (!me.taskTokens.isEmpty()) {
            System.err.println(me.taskTokens.size() + " background task(s) on virtual threads are "
                    + "still running past the shutdown window; they are left to finish");
        }
    }

    /// For a host whose loop failed: resumes its started tasks until each has
    /// finished, so every one unwinds -- its finally blocks run, its monitors are
    /// released -- rather than having its stack freed from under it. Its connections
    /// are past help. A host that stops normally has none left by now.
    private void finishOverrunningTasks(VtHost me) {
        while (true) {
            // A napping task is a running one: back on the ring each pass.
            wakeNappers(me, Long.MAX_VALUE);
            if (me.ringEmpty()) {
                if (me.taskWaiters() == 0) {
                    return;
                }
                pumpTaskWaiters(me, 50);
                continue;
            }
            int budget = me.ringCount;
            int tasks = 0;
            while (budget-- > 0 && !me.ringEmpty()) {
                long handle = me.ringTake();
                if (VirtualThread.descriptorOf(handle) < 0) {
                    advanceTask(me, handle);
                    tasks++;
                } else {
                    me.ringAdd(handle);
                }
            }
            if (tasks == 0) {
                if (me.taskWaiters() == 0) {
                    return;
                }
                pumpTaskWaiters(me, 50);
            }
        }
    }

    /// Waits, until the drain deadline, for every host to finish its tasks --
    /// except the host running a handler that called stop(): it cannot reach its
    /// drain until this returns, so waiting for it waited out the whole window,
    /// which the drain above already goes out of its way not to do.
    private void awaitTaskDrain(int callerFd) {
        VtHost[] hosts = vtHosts;
        if (hosts == null) {
            return;
        }
        // The caller's host: a handler's is the owner of its descriptor, a
        // virtual task's the host it was given to. Either cannot drain until
        // this returns, and waiting for it waited out the whole window.
        VtHost callersHost = callerFd >= 0 ? ownerOf(callerFd) : (VtHost) TASK_HOST.get();
        while (System.currentTimeMillis() < taskDrainDeadline + 50) {
            boolean all = true;
            for (VtHost element : hosts) {
                if (element != null && element != callersHost) { //NOPMD CompareObjectsWithEquals - hosts are compared by identity
                    synchronized (element.inbox) {
                        all &= element.tasksDrained;
                    }
                }
            }
            if (all) {
                return;
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /// One host thread: run whoever is ready, then poll for more.
    ///
    /// Everything it touches belongs to it. The run queue is a plain LinkedList
    /// because no other thread can reach it, and the descriptor table is a plain
    /// long[] for the same reason -- affinity is what buys that, and it is worth
    /// more than the lock it saves, because it is also what makes the VM's
    /// per-thread allocator state correct under a parked virtual thread.
    private void runVirtualThreadHost(int index) {
        VtHost me = vtHosts[index];
        VirtualThread.enterHost(hostBase, hostBase + index);
        try {
            runVirtualThreadHostLoop(me, index);
        } catch (RuntimeException | Error err) {
            // Said NOW, not after the drain below: that waits out its whole window
            // for tasks first, and a host that died this way left every virtual
            // thread on it stranded -- the server stops answering while this
            // line would still be minutes away.
            if (running) {
                System.err.println("virtual thread host " + index + " died while the server "
                        + "was running: " + err);
                err.printStackTrace();
            }
            throw err;
        } finally {
            // Every way out, the early returns on a failed poller included, or
            // stop() would wait out the whole window for a flag never set.
            if (!me.taskTokens.isEmpty()) {
                abandonUnstartedTasks(me);
            }
            synchronized (me.inbox) {
                me.settled = true;
                me.beingServed = 0;
                me.tasksDrained = true;
            }
            finishOverrunningTasks(me);
        }
    }

    private void runVirtualThreadHostLoop(VtHost me, int index) {
        int[] ready = new int[READY_CAPACITY];
        int listenFd = listener.getFd();
        boolean owner = (index == 0);       // only one host accepts
        while (running || !settleStoppingHost(me)) {
            drainNudges(me);
            drainTaskInbox(me);
            takeFresh(me);
            // Runnable virtual threads first: they wait for a turn, not for the
            // network, so polling before running them would delay them by the
            // whole poll timeout.
            boolean ranSome = drainRunnable(me);
            long nextNap = wakeNappers(me, schedulerMillis());
            // Outbound waits whose timeout ran out go back to the ring, and the
            // poll below sleeps no longer than the next one is due.
            nextNap = Math.min(nextNap, wakeExpiredWaiters(me, schedulerMillis()));
            int timeout = 250;
            if (ranSome || !me.ringEmpty()) {
                timeout = 0;
            } else if (nextNap != Long.MAX_VALUE) {
                // Sleep in the poll until the earliest nap is due, not the full
                // idle interval: the napper wakes on time, and nothing spins.
                timeout = (int) Math.max(0, Math.min(250, nextNap - schedulerMillis()));
            }
            if (!running) {
                timeout = Math.min(timeout, STOPPING_POLL_MILLIS);
            }
            int n;
            long sweepAt = 0;
            try {
                n = me.poller.await(ready, timeout);
                takeFresh(me);          // before a descriptor of theirs is looked up
                // On ELAPSED TIME, not on an idle poll. Sweeping only when a poll
                // came back empty meant a host that always had at least one event
                // never swept at all -- and a client can keep that true with a
                // trickle of traffic while its other connections sit silent, so
                // the deadline that exists to shed them never runs and they
                // accumulate to the process ceiling. Busy is exactly when the
                // sweep matters.
                //
                // An empty poll sweeps too, but only one that WAITED. Under load
                // most polls are the non-blocking kind (timeout 0, because a
                // virtual thread is runnable) and come back empty at once:
                // sweeping on those walked the whole descriptor table several
                // times per request.
                long now = System.currentTimeMillis();
                if ((n == 0 && timeout > 0) || now - me.lastSweep >= SWEEP_INTERVAL_MILLIS) {
                    me.lastSweep = now;
                    sweepAt = now;
                }
            } catch (IOException err) {
                if (running) {
                    System.err.println("poller failed: " + err);
                }
                return;
            }
            for (int iter = 0 ; iter < n ; iter++) {
                int fd = ready[iter];
                // A slot wakeWaiterAt blanked: an outbound wait with several
                // descriptors (curl's) that came back ready in the same batch
                // was woken by the first, and the rest are -1 here. Skipped as
                // the waiter-only loop above skips them. Reaching handleFor(-1)
                // threw ArrayIndexOutOfBounds out of this loop, which ended the
                // host and stranded every virtual thread on it -- the server
                // stopped answering mid push burst (1 boot in ~20).
                if (fd < 0) {
                    continue;
                }
                if (fd == me.wakeRead) {
                    // A task was queued; the top of the loop picks it up.
                    Reactor.drainWake(fd);
                    continue;
                }
                // Once stopping the listener is closed, and its number may already be
                // an outbound descriptor's, which has a waiter.
                if (owner && fd == listenFd && (running || me.waiterFor(fd) == 0)) {
                    acceptAll();
                    try {
                        me.poller.modify(listenFd, CONN_EVENTS);
                    } catch (IOException err) {
                        if (running) {
                            System.err.println("could not re-arm the listener: " + err);
                            return;
                        }
                    }
                    continue;
                }
                // An OUTBOUND descriptor a virtual thread is parked on. Checked
                // before advance(), which would take a descriptor it has no handle
                // for as a newly accepted connection.
                long waiter = me.waiterFor(fd);
                if (waiter != 0) {
                    int slot = me.waiterIndex(waiter);
                    if (slot >= 0) {
                        wakeWaiterAt(me, slot, ready, iter + 1, n);
                    } else {
                        me.setWaiter(fd, 0);
                    }
                    continue;
                }
                long handle = me.handleFor(fd);
                if (handle == 0 && !me.isArmed(fd)) {
                    continue;           // moved to another host; see moveFresh
                }
                advance(me, fd, handle);
            }
            // After what was ready: a request that came in time is not late because this
            // host was busy when its connection's deadline passed. And as of the poll: one
            // that passed since may have a request waiting that no poll has seen.
            if (sweepAt != 0) {
                sweepDeadlines(me, sweepAt);
            }
        }
    }

    /// Run the virtual threads that are ready. True if any were.
    private boolean drainRunnable(VtHost me) {
        boolean any = false;
        int budget = me.ringCount;          // one pass, so a busy one cannot starve the poller
        while (budget-- > 0 && !me.ringEmpty()) {
            long handle = me.ringTake();
            any = true;
            int fd = VirtualThread.descriptorOf(handle);
            if (fd < 0) {
                advanceTask(me, handle);
            } else {
                advance(me, fd, handle);
            }
        }
        return any;
    }

    /// Give a connection's virtual thread its turn, creating it on first sight,
    /// and do whatever its answer asks for.
    ///
    /// The three answers are the whole scheduler. FINISHED means the connection is
    /// over. PARKED_IO means it wants bytes, so the descriptor goes back to this
    /// host's poller. RUNNABLE means it gave up its turn but is ready now -- it
    /// waited on the collector, or its time slice was over -- and handing that one to the
    /// poller would wait for a client that is itself waiting for the response this
    /// virtual thread still owes it.
    private void advance(VtHost me, int fd, long handle) {
        if (fd < 0) {
            return;
        }
        if (handle == 0) {
            handle = VirtualThread.create(fd, vtStackBytes);
            if (handle == 0) {
                // No stack. Serving it on this thread is not an option here: the
                // keep-alive wait is indefinite because it expects to park, so
                // this host would never poll again. Refuse instead, and say so
                // once -- a server quietly dropping to zero is far worse.
                if (vtCreateFailures.incrementAndGet() == 1) {
                    System.err.println("virtual thread creation failed; "
                            + "refusing connections rather than pinning a host");
                }
                connectionsRefused.incrementAndGet();
                drop(fd);
                return;
            }
            me.setHandle(fd, handle);
        }
        me.setDeadline(fd, 0);      // it is running, so it is not idle
        int state = VirtualThread.resume(handle);
        if (state != VirtualThread.FINISHED) {
            // IT STOPPED MID-REQUEST, and this is the only instant at which that
            // is knowable before another virtual thread runs on this host.
            //
            // The zero-copy read hands back storage that is __thread -- one buffer
            // per HOST thread, shared by every virtual thread multiplexed onto it
            // -- and a Request parsed out of it holds slices into exactly that
            // memory for as long as its handler runs. fill() already copies before
            // a second read WITHIN one request, but a virtual thread does not have
            // to be reading to give the host away: allocation backpressure or a
            // fairness yield hands it over from anywhere, the handler included.
            // The next connection resumed here then reads into the same storage,
            // and the first request's headers, path and method are answered out of
            // another client's bytes -- or, since the array's length is set per
            // read, vanish entirely. Either way one request is being served with
            // another's, which is an authorization decision made on the wrong
            // request.
            //
            // Copying HERE rather than before every handler dispatch is what keeps
            // the optimisation: a request that is read, served and written without
            // ever stopping -- the whole of /plaintext -- never reaches this line,
            // so the steady state still allocates nothing per request.
            //
            // Or not copying at all: one that is ready to go on was stopped wherever it
            // happened to be, and keeps the buffer. See keepBorrowed.
            Conn stopped = me.connOf(fd);
            if (stopped != null && stopped.borrowed) {
                if (state == VirtualThread.RUNNABLE) {
                    stopped.keepBorrowed();
                } else {
                    stopped.detachPreservingOffsets();
                }
            }
        }
        if (state == VirtualThread.FINISHED) {
            // The thread handed its connection back (armConnection) and has now
            // really finished: watch it for the next request. drop() clears the
            // request, so a closed or reused number is never registered here.
            if (me.handleFor(fd) == handle && me.takeRearm(fd)) {
                try {
                    if (!me.isArmed(fd)) {
                        me.poller.add(fd, CONN_EVENTS);
                        me.setArmed(fd, true);
                    }
                    // An HTTP/2 client that said nothing more kept its connection for ever.
                    // Only with no stream under way: one that reads a large answer slowly
                    // owes nothing until it has used up its window.
                    Object h2 = http2Sessions.get(Integer.valueOf(fd));
                    if (h2 == null || !((Http2) h2).hasOpenStreams()) {
                        me.setDeadline(fd, System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS);
                    }
                } catch (IOException err) {
                    System.err.println("could not re-arm fd=" + fd
                            + " after its turn, so the connection was dropped: " + err);
                    drop(fd);
                }
            }
            // Only the handle, and only if it is still ours. Everything else this
            // host held for the descriptor was cleared by drop() BEFORE the close,
            // which is the only moment at which the number is still guaranteed to
            // mean this connection. Clearing it here instead wiped the arm flag of
            // whatever connection had since been given the number, and the next time
            // that one parked it was re-added to an epoll set that already held it --
            // EEXIST, an IOException, and a connection dropped with no response at
            // all. See drop().
            // Off the poller while the handle still keeps the number, when another thread
            // ended this connection: shut down it reads as ready for ever, and without a
            // handle that meant a new virtual thread each time, on a dead connection.
            if (me.handleFor(fd) == handle && me.isArmed(fd)
                    && !liveConnections.containsKey(Integer.valueOf(fd))) {
                me.poller.remove(fd);
                me.forget(fd);
            }
            me.releaseHandle(fd, handle);
            VirtualThread.free(handle);
            closeLeft(me, fd);
            return;
        }
        if (state == VirtualThread.WAITING) {
            // Parked on an OUTBOUND descriptor -- the handler is inside a database
            // or HTTP call. Its own connection comes off the poller for the same
            // reason the RUNNABLE path below takes it off: readable bytes from
            // the client must not resume a virtual thread that is waiting on
            // something else, and a level-triggered set would report them on
            // every poll. The next ordinary park re-arms it. No idle deadline
            // either: the handler is working, and the call it is in carries its
            // own timeout.
            me.poller.remove(fd);
            me.setArmed(fd, false);
            me.setDeadline(fd, 0);      // a websocket's loop sets it before its handler runs
            parkWaiter(me, handle, false);
            return;
        }
        if (state == VirtualThread.RUNNABLE) {
            // Take it out of the poller for as long as it sits in the ring. It is
            // neither running nor parked, so a readable descriptor would otherwise
            // be reported and resumed here while the ring is about to resume it
            // too -- and the second resume of a handle the first one finished and
            // freed is a use-after-free. ONESHOT used to make this impossible by
            // disarming as it delivered.
            me.poller.remove(fd);
            me.setArmed(fd, false);
            me.setDeadline(fd, 0);
            ringOrNap(me, handle);
            return;
        }
        // Parked on I/O: start its clock. Nothing else will, and without it a
        // half-sent request parks a virtual thread for ever.
        //
        // A WEBSOCKET GETS ITS OWN ALLOWANCE. SOCKET_TIMEOUT_MILLIS is about a
        // client that began a request and stopped, and a websocket parked between
        // messages looks exactly like one -- so arming it here closed every
        // connection quiet for more than fifteen seconds, with both peers still
        // believing it was open and nothing logged on either side. The upgrade
        // sets the flag; this is where it has to be read, because advance() runs
        // on every park and overwrites whatever the upgrade set.
        me.setDeadline(fd, me.isWebSocket(fd) ? webSocketDeadline()
                : System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS);
        try {
            // Normally already armed and this is no syscall at all, which is the
            // point: a keep-alive connection is registered once at accept and
            // parks for every later request without touching epoll again. Only a
            // descriptor the RUNNABLE path disarmed has to come back, and it comes
            // back as an ADD because remove() really deregistered it.
            if (!me.isArmed(fd)) {
                me.poller.add(fd, CONN_EVENTS);
                me.setArmed(fd, true);
            }
        } catch (IOException err) {
            // SAID OUT LOUD, because the alternative was two CI runs lost to
            // "expected: <200> but was: <-1>" with an empty body and nothing else:
            // this path drops a connection that has already been accepted and read
            // from, without writing a response, so from the client it is
            // indistinguishable from a server that died. It should now be
            // unreachable -- it meant the descriptor was already in this host's
            // epoll set, which only happened when a finishing connection cleared
            // the arm flag of the connection that had been handed its number --
            // and if it ever fires again, the message is the thread to pull.
            System.err.println("could not re-arm fd=" + fd
                    + " for its next read, so the connection was dropped without a "
                    + "response: " + err);
            me.setHandle(fd, 0);
            VirtualThread.free(handle);
            if (!closeLeft(me, fd)) {
                drop(fd);
            }
        }
    }

    /// Close connections whose deadline passed while they were parked.
    ///
    /// Swept on the poll timeout rather than per event: a connection making
    /// progress is resumed by readability long before this runs, so the only
    /// descriptors it ever finds are the silent ones.
    private void sweepDeadlines(VtHost me, long now) {
        // A descriptor whose close was deferred for a writer that had not left
        // yet. Swept here because both modes already run one of these
        // periodically, and neither needs a thread of its own to do it.
        sweepDeferredCloses();
        long[] deadlines = me.deadlineByFd;
        for (int fd = 0 ; fd < deadlines.length ; fd++) {
            long at = deadlines[fd];
            if (at == 0 || at > now) {
                continue;
            }
            long handle = me.handleFor(fd);
            trace("deadline fd=" + fd + " handle=" + handle + " ws=" + me.isWebSocket(fd)
                    + " late=" + (now - at) + "ms");
            me.setDeadline(fd, 0);
            if (handle != 0 && me.isWebSocket(fd)) {
                // Woken rather than freed: its endpoint is owed an onClose.
                ServerSocket.shutdown(fd);
                continue;
            }
            if (handle != 0) {
                Conn conn = me.connOf(fd);
                me.setHandle(fd, 0);
                VirtualThread.free(handle);
                if (conn != null) {
                    conn.returnKept();
                }
                if (closeLeft(me, fd)) {
                    continue;
                }
            }
            drop(fd);
        }
    }

    // Arm a connection descriptor for its next request.
    //
    // The two modes need different calls and getting it wrong fails quietly in
    // both directions, which is why this is one place. Under ONESHOT the kernel
    // DISARMS a descriptor as it delivers it but leaves it registered, so coming
    // back is EPOLL_CTL_MOD; an EPOLL_CTL_ADD would fail with EEXIST and the
    // connection would hang for ever. The dispatching path removed the
    // descriptor before handing it over, so there it has to be an ADD.
    //
    // @param fresh true for a descriptor the poller has never seen -- one just
    // accepted -- which is an ADD either way.

    /// Hand a connection to a host and keep it there.
    ///
    /// Every accepted descriptor used to be registered with `reactor`, which IS
    /// host 0's poller, so every connection lived on host 0 and the other hosts
    /// polled empty sets for the life of the process. Virtual-thread mode was
    /// therefore single threaded: measured 0.75 of two pinned cores against the
    /// pool's 1.61 and Go's 1.49, while costing the LEAST cpu per request of the
    /// three (5.64 us against 9.78 and 6.87). It was not slower, it was narrower.
    ///
    /// Affinity is enforced by the poller -- a descriptor registered in one host's
    /// set is only ever reported to that host -- so choosing the set at accept
    /// time is what assigns the owner, and the virtual thread is then created by
    /// whichever host first sees it. The accept loop never touches another host's
    /// descriptor table, so that table stays single-writer: see deliver.
    private void armConnection(int fd, boolean fresh) throws IOException {
        if (!virtualThreads) {
            publishAndArm(fd, System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS, connEvents(fd));
            return;
        }
        if (fresh) {
            deliver(fd, hostForConnection());
            return;
        }
        // A virtual thread that hands its connection back here is about to
        // FINISH (an HTTP/2 turn, an HTTP/1 exchange with nothing pipelined), and
        // the poller is what starts the next one. Registering the descriptor NOW,
        // from the thread, lost connections: it still has to run its finally
        // blocks, and anything that makes it yield before it finishes -- a GC
        // stop and resume, allocation backpressure, the nap closeHttp2Wake takes
        // while a handler is still signalling -- lands it in advance() as
        // RUNNABLE, which takes the descriptor OFF the poller so the ring alone
        // resumes it. The thread then finished with nothing watching its
        // connection, and the client's next request was never read: an h2 stream
        // sent after its siblings were answered (http2PeerResetOfARunningStream-
        // SparesItsSiblings) timed out on CI, only under load and only on Linux
        // because nothing else contends for the host there. So the thread only
        // asks, and advance() registers the descriptor once the thread really has
        // FINISHED, when nothing can disarm it again. Re-arm has to name the SAME
        // poller, the owning host's, which is also the thread running this.
        ownerOf(fd).setRearm(fd);
    }

    /// Held while accepting and while moving accepted connections: by host 0, and by
    /// the supervisor when that host is busy.
    private final Object acceptLock = new Object();

    /// The next host in turn, passing over one whose current turn is overdue.
    private int hostForConnection() {
        int host = nextVtHost;
        for (int tries = 1 ; tries < vtHosts.length && overdue(host) ; tries++) {
            host = host + 1 >= vtHosts.length ? 0 : host + 1;
        }
        nextVtHost = host + 1 >= vtHosts.length ? 0 : host + 1;
        return host;
    }

    /// Gives an accepted connection to a host.
    ///
    /// Queued BEFORE the poller can report it, so the host finds it in the queue by the
    /// time it sees the descriptor. Its tables are not touched from here: they are the
    /// host's alone, and growing them while it wrote to them lost the write -- a
    /// connection above the table's size that was never read again.
    private void deliver(int fd, int index) throws IOException {
        VtHost host = vtHosts[index];
        Integer key = Integer.valueOf(fd);
        setVtOwner(fd, index);
        synchronized (host.inbox) {
            host.fresh.add(key);
        }
        try {
            host.poller.add(fd, CONN_EVENTS);
        } catch (IOException err) {
            boolean taken;
            synchronized (host.inbox) {
                taken = !host.fresh.remove(key);
            }
            // The host may have looked in between. The connection is its own from then on,
            // and it closes it at the deadline, as one that never says anything.
            if (!taken) {
                throw err;
            }
        }
    }

    /// Takes over the connections delivered to `me` since it last looked.
    private static void takeFresh(VtHost me) {
        // Without the lock first, for drainNudges' reason: a connection queued just
        // after this read is taken on the next pass, or as soon as it says something.
        if (me.fresh.isEmpty()) {
            return;
        }
        synchronized (me.inbox) {
            for (Object key : me.fresh) {
                int fd = ((Integer) key).intValue();
                me.setArmed(fd, true);
                // Its clock starts NOW, not when it first parks. A connection that sends
                // nothing never becomes readable, so advance() never runs for it and the
                // deadline it would have set never exists -- and SO_RCVTIMEO does not
                // close a socket that is only sitting in a poller. Without this, opening
                // connections and saying nothing fills MAX_CONNECTIONS and the server
                // starts refusing real ones.
                me.setDeadline(fd, System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS);
            }
            me.fresh.clear();
        }
    }

    /// Runs for as long as the hosts do, and keeps one long turn from holding up what
    /// does not need the host it is on. The turn itself ends at its next loop, if it can;
    /// see VirtualThread.supervise. One that cannot -- it is inside a native call, or
    /// holds a monitor -- still leaves its host's new connections to the others, and
    /// accepting them when that host is the one that accepts.
    private void superviseHosts() {
        try {
            while (!hostsMayEnd) {
                VirtualThread.supervise(hostBase, vtHosts.length);
                try {
                    relieveHosts();
                } catch (RuntimeException err) {
                    // Nothing is expected here. But without this thread no turn would end
                    // before its handler does, for as long as the server runs.
                    System.err.println("could not relieve a busy host: " + err);
                }
            }
        } finally {
            VirtualThread.supervise(hostBase, 0);   // leaves no loop asking whether its turn is over
        }
    }

    /// Whether this server's host `index` is in a turn that has outlasted its slice.
    private boolean overdue(int index) {
        return VirtualThread.overdue(hostBase + index);
    }

    private void relieveHosts() {
        for (int iter = 0 ; running && iter < vtHosts.length ; iter++) {
            if (overdue(iter)) {
                moveFresh(vtHosts[iter]);
                if (iter == 0) {
                    acceptAll();
                }
            }
        }
    }

    /// Gives the connections `from` has not looked at yet to hosts that will.
    private void moveFresh(VtHost from) {
        if (from.fresh.isEmpty()) {
            return;
        }
        synchronized (acceptLock) {
            if (!running || overdue(hostForConnection())) {
                return;                 // stopping, or no host is free
            }
            Integer[] moved;
            synchronized (from.inbox) {
                moved = (Integer[]) from.fresh.toArray(new Integer[from.fresh.size()]);
                from.fresh.clear();
            }
            for (Integer key : moved) {
                int fd = key.intValue();
                // Reported to the old host in the meantime, it is skipped there: the host
                // has neither a thread for it nor a record of it. See the poll loop.
                from.poller.remove(fd);
                try {
                    deliver(fd, hostForConnection());
                } catch (IOException err) {
                    drop(fd);
                }
            }
        }
    }

    private void acceptAll() {
        synchronized (acceptLock) {
            acceptPending();
        }
    }

    private void acceptPending() {
        while (running) {
            int fd = listener.accept();
            if (fd < 0) {
                return; // drained
            }
            trace("accepted fd=" + fd);
            if (MAX_CONNECTIONS > 0 && openConnections.get() >= MAX_CONNECTIONS) {
                // Accept-and-close rather than stop accepting: leaving it in the
                // backlog looks to the client like a server that hangs.
                trace("at the connection ceiling, refusing fd=" + fd);
                connectionsRefused.incrementAndGet();
                ServerSocket.closeFd(fd);
                continue;
            }
            try {
                ServerSocket.setBlocking(fd, false);
                ServerSocket.setTimeout(fd, SOCKET_TIMEOUT_MILLIS);
            } catch (IOException err) {
                // CLOSED HERE, not through drop(). Nothing has been registered for
                // this descriptor yet, and drop() declines to close what it does not
                // own -- so routing this failure there returned without closing and
                // leaked a descriptor per accept, which is one per connection for as
                // long as the option keeps failing. That is exactly the shape a bad
                // CN1_HTTP_TIMEOUT_MS used to produce before the clamp above, and it
                // stays reachable for any other setsockopt failure.
                trace("fd=" + fd + " rejected at accept: " + err);
                ServerSocket.closeFd(fd);
                continue;
            }
            try {
                // Registered BEFORE the poller can report it. Arming first would let
                // another host thread reach drop() for a descriptor this map has not
                // heard of yet, and drop declines to close what it does not own.
                liveConnections.put(Integer.valueOf(fd), Boolean.TRUE);
                openConnections.incrementAndGet();
                armConnection(fd, true);
                vtAccepts.incrementAndGet();
                connectionsAccepted.incrementAndGet();
            } catch (IOException err) {
                // Through drop() so the count it just incremented comes back down.
                drop(fd);
            }
        }
    }

    /// Takes the descriptor away from the reactor and gives it to a worker. It has
    /// to leave the poller BEFORE the worker starts reading: this is level
    /// triggered, so an fd left registered is reported ready again on the next turn
    /// and two workers end up on one connection.
    private void handOff(final int fd) {
        // It is about to be served, so the idle deadline no longer applies; the
        // request deadlines take over from here.
        pooledDeadlines.remove(Integer.valueOf(fd));
        trace("handOff fd=" + fd);
        reactor.remove(fd);
        pendingWork.incrementAndGet();
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    pendingWork.decrementAndGet();
                    serve(fd);
                }
            });
        } catch (RuntimeException err) {
            pendingWork.decrementAndGet();
            // The pool rejected it (shutting down). Closing is the honest answer;
            // holding the connection open would promise service that is not coming.
            drop(fd);
        }
    }

    /// The only place a served connection is closed, so the count stays honest.
    ///
    /// Idempotent, and it has to be: the stop() deadline closes what is still open
    /// while a worker may be using that same connection, and that worker calls here
    /// again on its next failed read. Closing twice decrements the count a second
    /// time and hands close() a descriptor number the OS may already have reused for
    /// something else, so the second call would shut down unrelated I/O. Winning the
    /// removal is what decides which call owns the teardown.
    private void drop(int fd) {
        if (liveConnections.remove(Integer.valueOf(fd)) == null) {
            trace("drop fd=" + fd + " (not live)");
            return;
        }
        dropClaimed(fd);
    }

    /// Ends the connection of `socket`, if it still has one. The application can hold a
    /// session long after the peer left, and end it when the number is another client's.
    ///
    /// One step under the lock drop() claims a connection with: while the session is in
    /// the map its descriptor is open, so the connection claimed here is its own.
    private void dropSession(int fd, WebSocketSession socket) {
        synchronized (liveConnections) {
            if (webSockets.get(Integer.valueOf(fd)) != socket //NOPMD CompareObjectsWithEquals - identity of the session
                    || liveConnections.remove(Integer.valueOf(fd)) == null) {
                return;
            }
        }
        dropClaimed(fd);
    }

    /// The rest of drop(), for whoever took `fd` out of liveConnections.
    private void dropClaimed(int fd) {
        trace("drop fd=" + fd);
        // Before anything else: a descriptor number is reused as soon as it is
        // closed, so an entry left behind here would time out the NEXT connection
        // to be handed that number.
        pooledDeadlines.remove(Integer.valueOf(fd));
        Object parkedConn = parkedConns.remove(Integer.valueOf(fd));
        if (parkedConn != null) {
            ((Conn) parkedConn).discardBody();      // its spool file and upload budget
        }
        parkedWebSockets.remove(Integer.valueOf(fd));
        http2Pending.remove(Integer.valueOf(fd));
        pooledHandshakeDeadlines.remove(Integer.valueOf(fd));
        Object handshaking = pooledHandshakes.remove(Integer.valueOf(fd));
        if (handshaking != null) {
            Tls.closeSession(((Long) handshaking).longValue());
        }
        // The same rule for the virtual-thread tables, which had no equivalent and
        // were cleared AFTER the close instead, from advance(). The descriptor is
        // still open on this line, so ownerOf() still names this connection's host
        // and the slots are certainly still this connection's; one line later the
        // number can belong to somebody else.
        forgetVtState(fd);
        // The same window, and for the reason the comment above gives: the number
        // still means this connection on this line and may not on the next. A
        // session that still has a writer inside it defers the close rather than
        // freeing a number that thread is about to write into.
        Object socket = webSockets.remove(Integer.valueOf(fd));
        if (socket != null && !((WebSocketSession) socket).retire()) {
            trace("drop fd=" + fd + " deferred: a writer is inside");
            if (!virtualThreads) {
                // A pooled websocket may be parked in the reactor. Left there, the
                // peer's next frame would be handed to a worker that no longer
                // finds the session and parses websocket bytes as HTTP.
                reactor.remove(fd);
            }
            deferredCloses.put(Integer.valueOf(fd), socket);
            // The TLS session goes with it, or this early return skips the
            // Tls.closeSession below and the sweep -- which only closes the
            // descriptor -- leaks one native SSL session per slow-writer
            // disconnect. Worse, if the number is reused the map entry is
            // overwritten and the handle can no longer be reached at all.
            Object deferredTls = sessions.remove(Integer.valueOf(fd));
            if (deferredTls != null) {
                deferredTlsSessions.put(Integer.valueOf(fd), deferredTls);
            }
            return;
        }
        Object h2 = http2Sessions.remove(Integer.valueOf(fd));
        if (h2 != null) {
            ((Http2) h2).close();
        }
        abandonHttp2Spans(fd);
        Object session = sessions.remove(Integer.valueOf(fd));
        if (session != null && hasOtherOwner(fd)) {
            // Its virtual thread is parked inside a read on it, and wakes there. Freed
            // with the descriptor, by closeLeft() or below.
            deferredTlsSessions.put(Integer.valueOf(fd), session);
        } else if (session != null) {
            Tls.closeSession(((Long) session).longValue());
        }
        // Not while a virtual thread still has it. The number would go to the next
        // connection, and with it, in the host's table, that virtual thread: an HTTP/2 one
        // naps after this until its handlers have returned, and a websocket's is parked
        // when another thread aborts it. The new client was never answered, and the old
        // virtual thread resumed and freed by two owners. Shut down, the client sees the
        // end now and a parked reader wakes; closeLeft() closes the number after it.
        if (vtHosts != null && ownerOf(fd).leave(fd, answeredEarly.contains(Integer.valueOf(fd)))) {
            return;
        }
        forgetVtState(fd);      // it can have ended since the first time
        closeDeferredTls(fd);
        closeConnection(fd);
    }

    /// Whether a virtual thread other than the caller has this connection.
    private boolean hasOtherOwner(int fd) {
        if (vtHosts == null) {
            return false;
        }
        long handle = ownerOf(fd).handleFor(fd);
        return handle != 0 && handle != VirtualThread.current();
    }

    private void closeDeferredTls(int fd) {
        Object tls = deferredTlsSessions.remove(Integer.valueOf(fd));
        if (tls != null) {
            Tls.closeSession(((Long) tls).longValue());
        }
    }

    /// Connections given an answer that did not wait for all the client was sending, so
    /// bytes may be unread or still arriving. Their close is LingeringClose's.
    private final java.util.Set answeredEarly = java.util.Collections.synchronizedSet(new java.util.HashSet());
    private final LingeringClose lingeringClose = new LingeringClose(openConnections);

    /// The end of every connection: nothing but the descriptor is left of it.
    private void closeConnection(int fd) {
        if (answeredEarly.remove(Integer.valueOf(fd))) {
            if (vtHosts != null) {
                // close() would have taken it out of the host's poller. Left in there, it
                // reads as ready for as long as the client sends, to a host that has
                // forgotten it.
                ownerOf(fd).poller.remove(fd);
            }
            lingeringClose.begin(fd);
            return;
        }
        ServerSocket.closeFd(fd);
        openConnections.decrementAndGet();
    }

    /// Closes what drop() left open because the virtual thread that is now gone had it.
    /// True when it did: the number may be another connection's from here on.
    private boolean closeLeft(VtHost me, int fd) {
        if (!me.takeLeft(fd)) {
            return false;
        }
        me.forget(fd);      // the virtual thread went on after drop() did this
        closeDeferredTls(fd);
        closeConnection(fd);
        return true;
    }

    // ------------------------------------------------------------------------
    // WebSocket
    // ------------------------------------------------------------------------

    /// Whether this request is asking to become a websocket.
    ///
    /// Ordered cheapest first, so an ordinary request pays one field read. The two
    /// header tests use headerContains, which walks the slice form without building
    /// a String and searches EVERY occurrence of the field -- both of which matter:
    /// `Connection: keep-alive, Upgrade` is what a browser sends, and a substring
    /// test would find `upgrade` inside an unrelated token.
    private boolean isUpgradeRequest(Request request) {
        if (webSocketRouter == null && webSocketRoutes.isEmpty()) {
            return false;
        }
        return "GET".equals(request.getMethod())
                && request.headerContains("upgrade", "websocket")
                && request.headerContains("connection", "upgrade");
    }

    /// The endpoint for a path: an exact route first, then the router.
    private WebSocket routeWebSocket(Request request, String path) throws Exception {
        Object exact = webSocketRoutes.get(path);
        if (exact != null) {
            // Names the handshake span as the generated HTTP routers name theirs,
            // or every endpoint's handshake is one operation called "GET". The
            // registered path is literal (refused with a '%' or a '?') and matched
            // exactly, so it IS the route template. A fallback router names its
            // own, as any hand-written router does.
            Tracing.route(path);
            return (WebSocket) exact;
        }
        WebSocketHandler router = webSocketRouter;
        return router == null ? null : router.open(request);
    }

    /// Validates the handshake, writes the 101 and runs the session.
    ///
    /// Answers true when the connection has been taken over -- whether the session
    /// succeeded or not, it is no longer HTTP and the caller must return. False
    /// means the request was refused with a status and the connection is still an
    /// ordinary HTTP one.
    private boolean tryUpgrade(Conn conn, int fd, long session, Request request, Span span) {
        // Marked for the handshake: the router, getSubprotocols() and onOpen() are
        // application code, and a stop() from one of them must defer its
        // teardown and discount this connection, as from any other callback --
        // unmarked, it waited out the drain on its own connection and then tore
        // down the beans and the pool under the callback it was called from.
        SERVING_UPGRADE.set(Boolean.TRUE);
        try {
            return tryUpgradeMarked(conn, fd, session, request, span);
        } finally {
            SERVING_UPGRADE.set(null);
        }
    }

    private boolean tryUpgradeMarked(Conn conn, int fd, long session, Request request,
                                     Span span) {
        // THE CANONICAL PATH, which is what pathIs compares for every HTTP route.
        // Taking the raw target substring instead meant `/ch%61t` missed the
        // websocket route for `/chat` and fell through to the catch-all router or
        // a 404 -- so which endpoint served a client, and which credentials it was
        // checked against, depended on how the client spelled the URI. pathFrom
        // excludes the query and decodes the unreserved octets, exactly as the
        // HTTP router sees them.
        String path = request.pathFrom(0);
        String target = request.getTarget();
        String query = null;
        int question = target == null ? -1 : target.indexOf('?');
        if (question >= 0) {
            query = target.substring(question + 1);
        }

        // RFC 6455 4.2.1. Each refusal answers a specific status: a dropped
        // connection is indistinguishable from a dead server, which is the same
        // reason ProtocolException carries one on the request path.
        if (!acceptingUpgrades) {
            // Draining. Taking this one would add a session the goodbye pass has
            // already been past, and it would be shut down without a Close.
            writeStatusOnly(conn, 503, "the server is shutting down");
            return false;
        }
        if (!"HTTP/1.1".equals(request.getVersion())) {
            writeStatusOnly(conn, 400, "a websocket upgrade requires HTTP/1.1");
            return false;
        }
        String version = request.getHeader("sec-websocket-version");
        if (!WebSocketHandshake.VERSION.equals(version)) {
            // 426 naming the version this server speaks, which is what lets a
            // client that opened with an older draft retry rather than guess.
            writeUpgradeRequired(conn);
            return false;
        }
        if (request.countHeader("sec-websocket-key") != 1) {
            // getHeader joins repeats with ", ", so two keys would decode as one
            // long blob and yield a well-formed accept for a handshake the peer
            // believes failed.
            writeStatusOnly(conn, 400, "exactly one Sec-WebSocket-Key is required");
            return false;
        }
        String key = request.getHeader("sec-websocket-key");
        if (!WebSocketHandshake.keyIsWellFormed(key)) {
            writeStatusOnly(conn, 400, "Sec-WebSocket-Key must be sixteen base64 bytes");
            return false;
        }
        // A handshake carrying a body is a framing-desynchronisation primitive:
        // whatever readRequest did not take off the socket would be read as the
        // first websocket frames.
        String contentLength = request.getHeader("content-length");
        if ((contentLength != null && !"0".equals(contentLength.trim()))
                || request.getHeader("transfer-encoding") != null) {
            writeStatusOnly(conn, 400, "a websocket handshake carries no body");
            return false;
        }

        // Before the route is chosen, so a handshake the guard refuses learns
        // nothing about which paths have an endpoint behind them -- an HTTP
        // request to a path that does not exist is refused the same way.
        Response upgrade = null;
        if (handler instanceof UpgradeGuard) {
            upgrade = ((UpgradeGuard) handler).checkUpgrade(request);
            if (upgrade != null && upgrade.status != 101) {
                writeRefusedUpgrade(conn, fd, session, upgrade);
                return false;
            }
        }

        WebSocket endpoint;
        try {
            endpoint = routeWebSocket(request, path);
        } catch (Exception err) {
            System.err.println("websocket router failed: " + err);
            writeRefusedUpgrade(conn, fd, session, Response.text(500, "internal error")
                    .withHeaders(upgrade == null ? null : upgrade.extraHeaders));
            return false;
        }
        if (endpoint == null) {
            writeRefusedUpgrade(conn, fd, session, Response.text(404, "not found")
                    .withHeaders(upgrade == null ? null : upgrade.extraHeaders));
            return false;
        }
        if (endpoint instanceof UpgradeRefusal) {
            Response refused = ((UpgradeRefusal) endpoint).response;
            if (refused.status < 400 || refused.status > 599) {
                System.err.println("websocket refusal with status " + refused.status
                        + " answered as 500");
                refused = Response.text(500, "internal error");
            }
            writeRefusedUpgrade(conn, fd, session, refused.withHeaders(
                    mergeHeaders(refused.extraHeaders,
                            upgrade == null ? null : upgrade.extraHeaders)));
            return false;
        }

        String subprotocol;
        try {
            // Application code, exactly like the router above. Uncaught, it
            // escapes serveOne entirely -- and by this point the descriptor has
            // been taken out of the reactor, so nothing would ever close it: the
            // client hangs and the entry sits in liveConnections until shutdown.
            subprotocol = WebSocketHandshake.selectSubprotocol(
                    request.getHeader("sec-websocket-protocol"), endpoint.getSubprotocols());
        } catch (RuntimeException err) {
            System.err.println("websocket endpoint getSubprotocols failed: " + err);
            writeRefusedUpgrade(conn, fd, session, Response.text(500, "internal error")
                    .withHeaders(upgrade == null ? null : upgrade.extraHeaders));
            return false;
        }

        Map endpointHeaders;
        try {
            // Application code too, and asked before the borrow ends for the same
            // reason: a failure is still answerable with a status.
            endpointHeaders = endpoint.getHandshakeHeaders();
        } catch (RuntimeException err) {
            System.err.println("websocket endpoint getHandshakeHeaders failed: " + err);
            writeRefusedUpgrade(conn, fd, session, Response.text(500, "internal error")
                    .withHeaders(upgrade == null ? null : upgrade.extraHeaders));
            return false;
        }
        Map handshakeExtra = mergeHeaders(upgrade == null ? null : upgrade.extraHeaders,
                endpointHeaders);

        // Snapshot what the session needs BEFORE the buffer the Request was parsed
        // from stops being the one this connection holds. getHeaders() builds
        // Strings, which survive; the slices behind them do not.
        Map handshakeHeaders = request.getHeaders();

        // The borrow ends here. releaseBorrowed copies whatever the client
        // pipelined behind its handshake into an owned array -- and a client is
        // free to put its first frame in the same segment as the GET, so dropping
        // those bytes hangs the connection rather than losing a message. After
        // this the session owns its buffer and never touches conn.buffer again,
        // which is what keeps a websocket out of a per-host-thread borrow scheme
        // it would otherwise defeat at every park.
        conn.releaseBorrowed();
        int pendingLength = conn.available();
        byte[] pending = new byte[pendingLength];
        if (pendingLength > 0) {
            System.arraycopy(conn.buffer, conn.pos, pending, 0, pendingLength);
        }
        conn.liveRequest = null;
        conn.parsedFromBuffer = false;
        conn.buffer = EMPTY_BODY;
        conn.pos = 0;
        conn.releaseIdleMemory();
        // A buffer kept because this request was stopped in the middle goes back now, and not
        // when the session ends, which can be hours from here.
        conn.returnKept();

        try {
            writeHandshakeResponse(conn, WebSocketHandshake.accept(key), subprotocol,
                    handshakeExtra);
        } catch (IOException err) {
            trace("fd=" + fd + " handshake write failed: " + err);
            // Handled here, not by the caller: this path reports the connection
            // as taken, so the caller will not end the handshake's span.
            Tracing.endServer(span, -1, null);
            drop(fd);
            return true;
        }

        WebSocketSession socket = new WebSocketSession(this, fd, session, endpoint, path, query,
                handshakeHeaders, subprotocol, webSocketIds.incrementAndGet(),
                pending, pendingLength);
        // The route's own limit, when the endpoint is the one registered at this
        // exact path (a fallback router's endpoint is under the server cap).
        Long routeLimit = (Long) webSocketLimits.get(path);
        if (routeLimit != null && webSocketRoutes.get(path) == endpoint) { // NOPMD CompareObjectsWithEquals - the same registered endpoint, not an equal one
            socket.messageLimit = Math.min(routeLimit.longValue(), MAX_WS_MESSAGE_BYTES);
        }
        socket.pooledReads = !virtualThreads;
        webSockets.put(Integer.valueOf(fd), socket);
        if (virtualThreads) {
            // Pool mode arms it only when the session parks: armed here, an
            // onOpen slower than the idle timeout let the sweep finish the
            // session on another worker while onOpen was still running.
            armWebSocketDeadline(fd);
        }
        applyWebSocketReadTimeout(fd);

        Exception onOpenError = null;
        try {
            endpoint.onOpen(socket);
        } catch (Exception err) {
            // CLOSED, not merely reported. An onOpen that throws is a session that
            // never finished initialising -- authentication refused, a resource
            // it needed missing -- and running the loop anyway leaves the client
            // connected and every later callback working against a half-built
            // endpoint. onText and onBinary already answer 1011 and finish; this
            // is the same failure and gets the same answer.
            reportWebSocketError(socket, err);
            socket.failOnOpen();
            onOpenError = err;
        }
        // The handshake's span ends HERE, with the 101 that was sent: it covered
        // routing, the subprotocol choice and onOpen -- so work onOpen starts is
        // its child -- and not the session, which can last for hours. Messages
        // after this are not spans of their own.
        Tracing.endServer(span, 101, onOpenError);
        // The session is not the handshake: its turns are marked by the pump.
        SERVING_UPGRADE.set(null);
        runWebSocket(fd, socket);
        return true;
    }

    // Replaces the request deadline with the websocket one.
    //
    // sweepDeadlines closes anything whose deadline has passed and treats 0 as
    // "none", and the pooled path keeps the same answer in pooledDeadlines. Both
    // are armed for a client that began a request and stopped -- which is exactly
    // what a websocket, idle by design, looks like. Fifteen seconds would shed
    // every one of them.

    /// When a parked websocket should be given up on. 0 means never.
    private static long webSocketDeadline() {
        return WS_IDLE_TIMEOUT_MILLIS <= 0 ? 0
                : System.currentTimeMillis() + WS_IDLE_TIMEOUT_MILLIS;
    }

    /// Gives the DESCRIPTOR the websocket's read timeout.
    ///
    /// The reactor bookkeeping above is only half of it, and on the pooled arm it
    /// is the half that does not matter: the worker keeps the descriptor blocking
    /// inside runWebSocket, so `pooledDeadlines` is never consulted while
    /// socket.fill() waits -- what actually times the read out is SO_RCVTIMEO,
    /// installed at accept as CN1_HTTP_TIMEOUT_MS. Left alone, a healthy idle
    /// websocket on Java SE or behind TLS was closed after fifteen seconds, and
    /// CN1_WS_IDLE_TIMEOUT_MS=0 did not disable it because it never reached the
    /// socket. Measured with a two-second HTTP timeout and a five-second idle: the
    /// connection was gone both with the default and with 0.
    private void applyWebSocketReadTimeout(int fd) {
        if (!virtualThreads) {
            // NOT on a pool worker. A pooled websocket is idle in the reactor, under
            // the parked deadline, and reads only in a turn the poller started --
            // so the receive deadline bounds a read that has already begun, and
            // that stays the request one. At five minutes, half a TLS record
            // (a mobile link splitting one across packets is routine) held the
            // worker in SSL_read's wait for all of it.
            return;
        }
        try {
            // THE RECEIVE DEADLINE ONLY. setTimeout sets both directions, and
            // using it here quietly moved the SEND bound from fifteen seconds to
            // five minutes -- and with CN1_WS_IDLE_TIMEOUT_MS=0 removed it
            // altogether, so a peer that stopped reading could block a broadcast
            // thread for ever. The send deadline stays exactly as accept left it.
            //
            // 0 means "no timeout" to setsockopt and to the Java SE twin, which is
            // what CN1_WS_IDLE_TIMEOUT_MS=0 asks for -- of the read alone.
            ServerSocket.setReceiveTimeout(fd, WS_IDLE_TIMEOUT_MILLIS <= 0
                    ? 0 : WS_IDLE_TIMEOUT_MILLIS);
        } catch (IOException err) {
            trace("fd=" + fd + " could not set the websocket read timeout: " + err);
        }
    }

    private void armWebSocketDeadline(int fd) {
        long at = webSocketDeadline();
        VtHost[] hosts = vtHosts;
        if (hosts != null) {
            VtHost owner = ownerOf(fd);
            if (owner != null) {
                // The flag as well as the deadline: advance() re-arms on every
                // park and needs to know this descriptor is not an HTTP request
                // that stalled.
                owner.setWebSocket(fd, true);
                owner.setDeadline(fd, at);
            }
            return;
        }
        if (at == 0) {
            pooledDeadlines.remove(Integer.valueOf(fd));
        } else {
            pooledDeadlines.put(Integer.valueOf(fd), Long.valueOf(at));
        }
    }

    // Runs a websocket until it finishes.
    //
    // Blocking, which is the right shape on a virtual thread: the park inside the
    // read is the same one an idle keep-alive connection already does, and a
    // parked virtual thread costs a stack rather than a host thread. On a pool
    // worker it is one turn at a time: see webSocketLoop.


    private void runWebSocket(int fd, WebSocketSession socket) {
        webSocketLoop(fd, socket, false);
    }

    /// Runs a websocket for as long as it has something to do.
    ///
    /// On a virtual thread that is the life of the connection: the read parks the
    /// virtual thread, which costs a stack and nothing else. On a pool worker it
    /// is ONE TURN. When the peer has nothing more to say the descriptor goes back
    /// to the reactor under the websocket idle deadline and the worker returns to
    /// the pool; the next frame brings it back through handOff and serve, which
    /// finds the session in `webSockets` and lands here with `readFirst`.
    ///
    /// It used to block in fill() for the life of the connection, so `workerCount`
    /// was the ceiling on open websockets and past it the server accepted nothing
    /// -- the 2026-12-08 BuildCloud outage, and the reason a pool deployment could
    /// not serve devices that hold an idle socket open. A websocket holds a worker
    /// only while it has bytes to decode or a callback to run.
    ///
    /// @param readFirst true when the reactor handed back a parked session: the
    ///        descriptor is readable and the buffered frames were already pumped.
    private void webSocketLoop(int fd, WebSocketSession socket, boolean readFirst) {
        // serve() raised activeRequests for this descriptor, and workOutstanding()
        // counts it -- so an idle websocket would make stop() wait out its entire
        // drain window, every time, for a peer with nothing to say. Give it back
        // here and take it again in the finally, so serve()'s own decrement stays
        // balanced. A turn that is actually running is counted by webSocketTurns.
        // serve() counts nothing on a virtual thread.
        if (!virtualThreads) {
            activeRequests.decrementAndGet();
        }
        boolean parked = false;
        if (!virtualThreads) {
            // A pooled idle deadline exists only while the descriptor is PARKED.
            // Left armed during a turn, the reactor's sweep could expire a session
            // a worker is still inside and run onClose under it. parkWebSocket
            // arms it again on the way out.
            pooledDeadlines.remove(Integer.valueOf(fd));
        }
        try {
            boolean read = readFirst;
            while (!socket.isFinished()) {
                if (read) {
                    boolean more;
                    try {
                        more = socket.fill();
                    } catch (IOException err) {
                        // Usually the peer going away, which is 1006 and entirely
                        // ordinary -- but a reset or a genuine read error arrives
                        // here too, and WebSocket.onError promises to name I/O
                        // failures. Without this an application cannot tell a
                        // broken connection from a clean EOF.
                        trace("ws fd=" + fd + " fill threw " + err);
                        reportWebSocketError(socket, err);
                        break;
                    }
                    if (!more) {
                        trace("ws fd=" + fd + " fill: end of stream");
                        break;
                    }
                    if (virtualThreads) {
                        armWebSocketDeadline(fd);  // re-armed from the last activity
                    }
                }
                read = true;
                webSocketTurns.incrementAndGet();
                SERVING_WS.set(Boolean.TRUE);
                boolean before = VirtualThread.isSliced();
                VirtualThread.sliced(true);
                try {
                    socket.pump();
                } catch (IOException err) {
                    reportWebSocketError(socket, err);
                    break;
                } finally {
                    // Never held across a read. An idle websocket would otherwise
                    // hold it for the life of the connection, and stop() would
                    // wait out its whole drain window for a peer that has nothing
                    // to say.
                    VirtualThread.sliced(before);
                    SERVING_WS.set(null);
                    webSocketTurns.decrementAndGet();
                }
                if (socket.isFinished()) {
                    trace("ws fd=" + fd + " finished");
                    break;
                }
                if (!virtualThreads && quietWebSocket(fd)) {
                    // The session is NOT touched after this: once the reactor
                    // holds the descriptor another worker may already be in it.
                    parked = parkWebSocket(fd, socket);
                    break;
                }
            }
        } finally {
            if (!virtualThreads) {
                activeRequests.incrementAndGet();
            }
            if (!parked) {
                finishWebSocket(fd, socket);
            }
        }
    }

    /// Whether a pooled websocket has nothing to read right now, after the same
    /// short linger a keep-alive connection gets. Decrypted bytes OpenSSL already
    /// holds never make the socket readable, so the TLS session is asked first --
    /// parked with a record inside it, the frame would wait for the peer's next one.
    private boolean quietWebSocket(int fd) {
        try {
            if (Tls.pending(sessionOf(fd)) > 0) {
                return false;
            }
            return !ServerSocket.awaitReadable(fd, PARK_PROBE_MILLIS);
        } catch (IOException err) {
            // A poll that fails is a descriptor that is going; the read reports it.
            return false;
        }
    }

    /// Gives a quiet pooled websocket back to the reactor. False when it cannot be
    /// registered, and the caller finishes the session.
    private boolean parkWebSocket(int fd, WebSocketSession socket) {
        // Ownership token: whoever removes it -- the reader the reactor hands
        // the fd to, the idle sweep, or shutdown -- owns the session; the
        // others back off. Put before the deadline so the sweep can never see a
        // deadline without it.
        try {
            synchronized (liveConnections) {    // see dropSession
                if (webSockets.get(Integer.valueOf(fd)) != socket //NOPMD CompareObjectsWithEquals - identity of the session
                        || !liveConnections.containsKey(Integer.valueOf(fd))) {
                    return false;       // aborted, and the number may be another client's
                }
                parkedWebSockets.put(Integer.valueOf(fd), Boolean.TRUE);
                ServerSocket.setBlocking(fd, false);
                synchronized (pooledDeadlines) {    // one step for the sweep; see publishAndArm
                    armWebSocketDeadline(fd);
                    reactor.add(fd, connEvents(fd));
                }
            }
            trace("ws fd=" + fd + " parked");
            if (!acceptingUpgrades && parkedWebSockets.remove(Integer.valueOf(fd)) != null) {
                // Shutdown cleared the flag BEFORE taking its snapshot of parked
                // sessions, and the token went in before this read, so either the
                // snapshot saw the token (and the remove above fails) or this sees
                // the flag: a session parking during shutdown is never stranded.
                reactor.remove(fd);
                pooledDeadlines.remove(Integer.valueOf(fd));
                return false;   // the caller finishes it
            }
            return true;
        } catch (IOException err) {
            trace("ws fd=" + fd + " could not park: " + err);
            if (parkedWebSockets.remove(Integer.valueOf(fd)) == null) {
                return true;    // the sweep claimed it in between and will finish it
            }
            pooledDeadlines.remove(Integer.valueOf(fd));
            return false;
        }
    }

    /// A parked websocket the reactor handed back. The descriptor is readable.
    private void resumeWebSocket(int fd, WebSocketSession socket) {
        try {
            // As it was in the turn that parked it: plaintext pool reads block,
            // bounded by the websocket receive deadline applyWebSocketReadTimeout
            // installed. A TLS session stays non-blocking (see serveOneRelease).
            if (sessionOf(fd) == 0) {
                ServerSocket.setBlocking(fd, true);
            }
        } catch (IOException err) {
            reportWebSocketError(socket, err);
            activeRequests.decrementAndGet();
            try {
                finishWebSocket(fd, socket);
            } finally {
                activeRequests.incrementAndGet();
            }
            return;
        }
        webSocketLoop(fd, socket, true);
    }

    /// A parked websocket whose idle deadline passed. Finished on a worker, not on
    /// the reactor thread: onClose is application code and may block.
    private void expireParkedWebSocket(final int fd, final WebSocketSession socket) {
        if (parkedWebSockets.remove(Integer.valueOf(fd)) == null) {
            return;             // a reader resumed it first; it is live, not idle
        }
        reactor.remove(fd);
        finishClaimedWebSocket(fd, socket);
    }

    /// THE PARKED-WEBSOCKET OWNERSHIP RULE. A pooled websocket parked between
    /// turns has no worker; the parkedWebSockets token stands in for one.
    /// Whoever removes the token -- the reader the reactor hands it to, idle
    /// expiry, abort, or shutdown -- owns the session and must end it through
    /// finishWebSocket, the only exit, which delivers onClose exactly once
    /// (claimFinish) and drops the descriptor only while it is still this
    /// session's. Nobody else may drop a parked session's descriptor.
    ///
    /// This is that exit for the claimants with no worker of their own: onClose
    /// is application code, so it runs on a worker, counted as drain work so
    /// stop() waits for it; only a pool that refuses (it is shutting down)
    /// gets it inline, since nobody else is left to deliver it.
    private void finishClaimedWebSocket(final int fd, final WebSocketSession socket) {
        pendingWork.incrementAndGet();
        try {
            workers.execute(new Runnable() {
                @Override
                public void run() {
                    activeRequests.incrementAndGet();
                    pendingWork.decrementAndGet();
                    try {
                        finishWebSocket(fd, socket);
                    } finally {
                        activeRequests.decrementAndGet();
                    }
                }
            });
        } catch (RuntimeException err) {
            pendingWork.decrementAndGet();
            finishWebSocket(fd, socket);
        }
    }

    /// Tells the endpoint the connection is over, exactly once, then drops it.
    private void finishWebSocket(int fd, WebSocketSession socket) {
        if (!socket.claimFinish()) {
            return;             // onClose runs once, whichever path got here second
        }
        try {
            socket.getEndpoint().onClose(socket, socket.getCloseCode(), socket.getCloseReason());
        } catch (Exception err) {
            System.err.println("websocket onClose failed: " + err);
        }
        // Only while the number still means this session: an abort may have
        // dropped it while onClose was queued, and the kernel reuses numbers.
        dropSession(fd, socket);
    }

    private void reportWebSocketError(WebSocketSession socket, Exception err) {
        try {
            socket.getEndpoint().onError(socket, err);
        } catch (RuntimeException ignored) {
            // An endpoint whose error handler also throws does not take the server
            // with it.
        }
    }

    /// Sends 1001 to every open websocket, so a shutdown reads as one -- without
    /// letting a stalled peer hold the shutdown.
    ///
    /// Each of these writes can block: a sender whose peer stopped reading is
    /// inside the socket's send timeout, and a Close frame queued behind it waits
    /// for the same lock. Done in a loop on this thread, several such sessions cost
    /// their write timeouts SERIALLY, before `running` is even cleared and long
    /// before retire() gets to shutdown(2) them -- so a deployment could hang for
    /// minutes on peers that were already gone, none of it inside drainMillis.
    ///
    /// So the goodbyes go out on their own threads and this waits a bounded moment
    /// for them. A peer that does not take its Close in that window gets the
    /// descriptor-first teardown instead, which is what it would have got anyway.
    /// A pool-mode websocket parked in the reactor has no worker whose read the
    /// shutdown would wake, so a peer that never answers the goodbye would be
    /// dropped without onClose. Deliver it here, to every session still parked
    /// once the goodbyes have had their window.
    private void finishParkedWebSocketsForShutdown() {
        if (virtualThreads) {
            return;
        }
        List fds;
        synchronized (parkedWebSockets) {
            fds = new ArrayList(parkedWebSockets.keySet());
        }
        for (Object entry : fds) {
            Integer key = (Integer) entry;
            if (parkedWebSockets.remove(key) == null) {
                continue;           // its reader resumed it; that path finishes it
            }
            reactor.remove(key.intValue());
            Object socket = webSockets.get(key);
            if (socket != null) {
                // On a worker, counted: the drain below waits for it, and an
                // onClose that blocks cannot hold stop() with the listener open.
                finishClaimedWebSocket(key.intValue(), (WebSocketSession) socket);
            } else {
                drop(key.intValue());
            }
        }
    }

    private void closeWebSocketsForShutdown(long budgetMillis) {
        List open;
        synchronized (webSockets) {
            open = new ArrayList(webSockets.values());
        }
        if (open.isEmpty()) {
            return;
        }
        // A BOUNDED FLEET, not one thread per session. Each goodbye can block --
        // a peer that stopped reading holds its sender, and the Close queues
        // behind it -- so these cannot run on this thread in a loop. But nor can
        // there be one thread each: Thread.start() on the translated runtime is a
        // pthread with a 16MB stack that ABORTS THE PROCESS if creation fails, and
        // the default connection ceiling is 4096. A graceful shutdown that exhausts
        // threads, or kills the process outright, is worse than an abrupt one.
        //
        // So a small fixed number of threads walk the list through a shared cursor,
        // and the wait below is bounded whatever they get through. Whoever is not
        // reached gets the descriptor-first teardown, which is what they would
        // have got anyway.
        final List sessions = open;
        final java.util.concurrent.atomic.AtomicInteger cursor =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger running =
                new java.util.concurrent.atomic.AtomicInteger();
        int fleet = open.size() < SHUTDOWN_GOODBYE_THREADS
                ? open.size() : SHUTDOWN_GOODBYE_THREADS;
        running.set(fleet);
        for (int iter = 0 ; iter < fleet ; iter++) {
            Thread goodbye = new Thread(new Goodbyes(sessions, cursor, running));
            goodbye.setDaemon(true);
            try {
                goodbye.start();
            } catch (Throwable err) {
                // Out of threads is exactly the condition this bound exists to
                // avoid, and it is not a reason to fail the shutdown.
                running.decrementAndGet();
                break;
            }
        }
        long deadline = System.currentTimeMillis() + budgetMillis;
        while (running.get() > 0 && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(10);
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /// One of the goodbye threads: takes the next session off the shared cursor
    /// until the list runs out. Static, so it holds the three things it walks and
    /// not the server.
    private static final class Goodbyes implements Runnable {
        private final List sessions;
        private final java.util.concurrent.atomic.AtomicInteger cursor;
        private final java.util.concurrent.atomic.AtomicInteger running;

        Goodbyes(List sessions, java.util.concurrent.atomic.AtomicInteger cursor,
                java.util.concurrent.atomic.AtomicInteger running) {
            this.sessions = sessions;
            this.cursor = cursor;
            this.running = running;
        }

        @Override
        public void run() {
            try {
                while (true) {
                    int next = cursor.getAndIncrement();
                    if (next >= sessions.size()) {
                        return;
                    }
                    try {
                        ((WebSocketSession) sessions.get(next)).closeForShutdown();
                    } catch (RuntimeException ignored) {
                        // One peer's failure is not the others' problem.
                    }
                }
            } finally {
                running.decrementAndGet();
            }
        }
    }

    /// How many threads say goodbye at shutdown.
    ///
    /// Small on purpose: they exist only so one stalled peer cannot hold the
    /// others, and each is a real OS thread on the translated runtime.
    private static final int SHUTDOWN_GOODBYE_THREADS =
            envIntAtLeast("CN1_WS_SHUTDOWN_THREADS", 8, 1);

    /// Marks every remaining session unusable before stop()'s raw descriptor sweep.
    ///
    /// That sweep closes descriptors directly, bypassing drop() on purpose -- so
    /// without this a thread broadcasting during shutdown would write into a number
    /// that is about to belong to something else.
    private void retireWebSocketsForShutdown() {
        List open;
        synchronized (webSockets) {
            open = new ArrayList(webSockets.values());
            webSockets.clear();
        }
        for (Object item : open) {
            WebSocketSession session = (WebSocketSession) item;
            if (!session.retire()) {
                // A WRITER IS STILL INSIDE IT, and the sweep after this closes
                // descriptors directly. Discarding the answer here means freeing a
                // number that thread is about to write into -- and an external
                // websocket writer is not counted by workOutstanding(), so stop()
                // can return and a restarted server can be handed the same number
                // while the old write is still in flight. That is the
                // cross-connection corruption drop()'s deferred close exists to
                // prevent, so it gets the same treatment here.
                Integer key = Integer.valueOf(session.getFd());
                deferredCloses.put(key, session);
                Object tls = sessions.remove(key);
                if (tls != null) {
                    deferredTlsSessions.put(key, tls);
                }
            }
        }
    }

    /// Closes the descriptor behind a session, called from the session itself.
    void dropWebSocket(int fd, WebSocketSession socket) {
        // A parked session aborted from outside (a send that failed elsewhere)
        // has no worker to deliver its onClose; the abort claims it and ends it
        // through the one exit. Not parked: the turn running it finishes it.
        boolean parked;
        synchronized (liveConnections) {        // see dropSession
            if (webSockets.get(Integer.valueOf(fd)) != socket) { //NOPMD CompareObjectsWithEquals - identity of the session
                return;
            }
            parked = parkedWebSockets.remove(Integer.valueOf(fd)) != null;
            // In the same step, or its worker could park it in between and leave: nobody
            // would tell the endpoint.
            if (!parked && liveConnections.remove(Integer.valueOf(fd)) == null) {
                return;
            }
        }
        if (parked) {
            reactor.remove(fd);
            pooledDeadlines.remove(Integer.valueOf(fd));
            finishClaimedWebSocket(fd, socket);
            return;
        }
        dropClaimed(fd);
    }

    /// Descriptors whose close is waiting for a writer to leave.
    ///
    /// Closing a descriptor while another thread is inside a write to it frees a
    /// number that thread is about to use, and the kernel hands numbers out again
    /// immediately -- so the write lands in whatever connection was accepted next.
    /// Deferring leaks one descriptor for as long as that writer takes; closing
    /// anyway corrupts an unrelated connection. The leak is the better trade, and
    /// it is bounded because the session has already been shut down in both
    /// directions, so the writer fails rather than blocking.
    private final Map deferredCloses =
            java.util.Collections.synchronizedMap(new java.util.HashMap());
    /// The TLS session belonging to a descriptor whose close is deferred.
    private final Map deferredTlsSessions =
            java.util.Collections.synchronizedMap(new java.util.HashMap());

    /// Closes whatever finally has no writer left inside it.
    private void sweepDeferredCloses() {
        if (deferredCloses.isEmpty()) {
            return;
        }
        List done = new ArrayList();
        synchronized (deferredCloses) {
            java.util.Iterator entries = deferredCloses.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry entry = (Map.Entry) entries.next();
                // Non-blocking: this runs on the reactor thread, which is also
                // the accepting thread. See WebSocketSession.isQuiescent.
                // Nor while its virtual thread is there; see the end of drop().
                int deferred = ((Integer) entry.getKey()).intValue();
                if (((WebSocketSession) entry.getValue()).isQuiescent()
                        && (vtHosts == null || ownerOf(deferred).handleFor(deferred) == 0)) {
                    done.add(entry.getKey());
                    entries.remove();
                }
            }
        }
        for (Object item : done) {
            Integer key = (Integer) item;
            int fd = key.intValue();
            trace("deferred close fd=" + fd);
            Object tls = deferredTlsSessions.remove(key);
            if (tls != null) {
                Tls.closeSession(((Long) tls).longValue());
            }
            ServerSocket.closeFd(fd);
            openConnections.decrementAndGet();
        }
    }

    /// The 101.
    ///
    /// Not written through writeHeadAndBody, for four separate reasons, any one of
    /// which alone would be a silent bug: that writer always emits Content-Type and
    /// Content-Length; it emits Connection from the keep-alive flag rather than the
    /// literal `Upgrade` a 101 needs; isServerOwnedHeader refuses `connection` and
    /// `upgrade` from extraHeaders so there is no way to express them through it;
    /// and reason(101) answers "OK", which would put `HTTP/1.1 101 OK` on the wire.
    ///
    /// One write, for the same reason the response path combines its own: on a
    /// fresh connection two writes are two segments, and the client waits a round
    /// trip before it can send anything.
    private void writeHandshakeResponse(Conn conn, String accept, String subprotocol,
                                        Map extraHeaders)
            throws IOException {
        conn.reset();
        conn.put("HTTP/1.1 101 Switching Protocols\r\n");
        conn.put("Upgrade: websocket\r\n");
        conn.put("Connection: Upgrade\r\n");
        conn.put("Sec-WebSocket-Accept: ");
        conn.put(accept);
        conn.put("\r\n");
        if (subprotocol != null) {
            // Chosen from the endpoint's own list and checked to be a token, so it
            // cannot carry a CR or an LF. This response does not pass through the
            // response-splitting guard every other response here has, and that
            // check is what stands in for it.
            conn.put("Sec-WebSocket-Protocol: ");
            conn.put(subprotocol);
            conn.put("\r\n");
        }
        if (extraHeaders != null) {
            java.util.Iterator entries = extraHeaders.entrySet().iterator();
            while (entries.hasNext()) {
                Map.Entry entry = (Map.Entry) entries.next();
                String name = String.valueOf(entry.getKey());
                Object raw = entry.getValue();
                List values = raw instanceof List ? (List) raw : null;
                int count = values == null ? 1 : values.size();
                for (int i = 0 ; i < count ; i++) {
                    Object value = values == null ? raw : values.get(i);
                    String text = String.valueOf(value);
                    if (entry.getKey() != null && value != null && isHeaderName(name)
                            && isHeaderSafe(text) && !isServerOwnedHeader(name)
                            && !name.equalsIgnoreCase("Upgrade")
                            && !name.equalsIgnoreCase("Sec-WebSocket-Accept")
                            && !name.equalsIgnoreCase("Sec-WebSocket-Protocol")
                            && !name.equalsIgnoreCase("Sec-WebSocket-Extensions")) {
                        conn.put(name);
                        conn.put(": ");
                        conn.put(text);
                        conn.put("\r\n");
                    }
                }
            }
        }
        conn.put("\r\n");
        writeTo(conn.fd, conn.session, conn.out, 0, conn.outLength);
    }

    /// Both header maps in one, `first`'s entries before `second`'s; a name in
    /// both keeps every value. Header names are case-insensitive, so a name in
    /// `second` that differs from one in `first` only by case is merged into
    /// `first`'s spelling rather than written as a second header. Null when
    /// neither has any.
    static Map mergeHeaders(Map first, Map second) {
        if (first == null || first.isEmpty()) {
            return second;
        }
        if (second == null || second.isEmpty()) {
            return first;
        }
        Map merged = new LinkedHashMap(first);
        java.util.Iterator entries = second.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry entry = (Map.Entry) entries.next();
            Object key = sameHeaderKey(merged, entry.getKey());
            Object had = merged.get(key);
            if (had == null) {
                merged.put(key, entry.getValue());
                continue;
            }
            List values = new ArrayList();
            addValues(values, had);
            addValues(values, entry.getValue());
            merged.put(key, values);
        }
        return merged;
    }

    /// The key of `map` that names the same header as `name`, compared without
    /// regard to case; `name` itself when there is none.
    private static Object sameHeaderKey(Map map, Object name) {
        if (map.containsKey(name) || !(name instanceof String)) {
            return name;
        }
        java.util.Iterator keys = map.keySet().iterator();
        while (keys.hasNext()) {
            Object key = keys.next();
            if (key instanceof String && ((String) key).equalsIgnoreCase((String) name)) {
                return key;
            }
        }
        return name;
    }

    private static void addValues(List into, Object value) {
        if (value instanceof List) {
            into.addAll((List) value);
        } else {
            into.add(value);
        }
    }

    /// 426, naming the version this server speaks. RFC 6455 4.2.2 requires it.
    private void writeUpgradeRequired(Conn conn) {
        try {
            conn.reset();
            conn.put("HTTP/1.1 426 Upgrade Required\r\n");
            conn.put("Sec-WebSocket-Version: 13\r\n");
            conn.put("Content-Length: 0\r\n");
            conn.put("Connection: close\r\n\r\n");
            writeTo(conn.fd, conn.session, conn.out, 0, conn.outLength);
            conn.writtenStatus = 426;
            answeredEarly.add(Integer.valueOf(conn.fd));
        } catch (IOException ignored) {
            // The peer is already gone; there is nothing better to do here.
        }
    }

    /// Clear the per-descriptor state the owning virtual-thread host holds, if this
    /// server is running that way at all.
    ///
    /// Deliberately called with the descriptor still open. ownerOf() reads the owner
    /// table, and that table is only rewritten when a descriptor is ACCEPTED -- so
    /// asking after the close could name the host of a different connection that had
    /// been handed the same number, and clear its state instead of ours.
    private void forgetVtState(int fd) {
        VtHost[] hosts = vtHosts;
        if (hosts == null) {
            return;     // pool mode: pooledDeadlines above is the whole of it
        }
        if (hasOtherOwner(fd)) {
            // It goes on until it sees the end, and is on the poller as its flag says:
            // cleared under it, it was added a second time. See closeLeft().
            return;
        }
        ownerOf(fd).forget(fd);
    }

    /// 0 when this connection is plaintext.
    private long sessionOf(int fd) {
        Object session = sessions.get(Integer.valueOf(fd));
        return session == null ? 0 : ((Long) session).longValue();
    }

    static int readFrom(int fd, long session, byte[] buffer, int offset, int length)
            throws IOException {
        return session == 0 ? ServerSocket.read(fd, buffer, offset, length)
                            : Tls.read(session, buffer, offset, length);
    }

    static void writeTo(int fd, long session, byte[] buffer, int offset, int length)
            throws IOException {
        if (session == 0) {
            ServerSocket.write(fd, buffer, offset, length);
        } else {
            Tls.write(session, buffer, offset, length);
        }
    }

    private void serve(int fd) {
        trace("serve fd=" + fd);
        if (virtualThreads) {
            // Not counted: this stay is the life of the connection. See
            // connectionsBeingServed. The deadline sweep also frees the thread of a
            // silent client without unwinding it, so the count never came down again.
            serveOne(fd);
            return;
        }
        activeRequests.incrementAndGet();
        try {
            serveOne(fd);
        } finally {
            activeRequests.decrementAndGet();
        }
    }

    /// A malformed request that deserves a specific status before the close.
    /// The status a refusal from [#bodyContent] carries, or 400 for any other
    /// failure; for code outside this class, which cannot name ProtocolException.
    static int refusalStatus(IOException refused) {
        return refused instanceof ProtocolException ? ((ProtocolException) refused).status : 400;
    }

    private static final class ProtocolException extends IOException {
        final int status;

        ProtocolException(int status, String message) {
            super(message);
            this.status = status;
        }

        ProtocolException(int status, String message, Throwable cause) {
            super(message);
            initCause(cause);
            this.status = status;
        }
    }

    /// A connection plus whatever has been read from it and not yet consumed.
    ///
    /// The leftover is the point. A client may send a second request before reading
    /// the reply to the first, and both arrive in one read; a parser that keeps only
    /// the request it wanted silently drops the rest. That is not an exotic case --
    /// it is what pipelining is, and what a proxy does when it coalesces.
    private static final class Conn {
        /// The status of the last refusal or handshake written on this connection,
        /// -1 when none was. A websocket handshake's span reads it: tryUpgrade
        /// answers through several writers, and each records what it sent.
        int writtenStatus = -1;
        /// Pool mode: a head that is not all here yet parks the connection
        /// instead of blocking the worker. See ParkConnection.
        boolean parkable;
        /// The head's deadline, carried across a park. 0 when none is running.
        long headDeadline;
        /// Parked while telling an HTTP/2 preface from an HTTP/1.1 head.
        boolean sniffing;
        final int fd;
        final long session;
        /// The previous request's body array, for the next one of the same length
        /// to be copied into; see readRequest.
        byte[] bodyScratch;
        /// The request bodyScratch was read for. Kept here and not found through
        /// liveRequest, which an idle wait clears and a bodiless request replaces:
        /// the array's last reader may be several requests back.
        ///
        /// With the pooled Request (the default) the owner is the connection's one
        /// Request and this changes nothing observable. It matters with
        /// CN1_HTTP_POOL_REQUEST=0, where each request is its own object and one a
        /// handler kept past its exchange would otherwise read the next body. No
        /// test covers that path: the backend tests run pooled, and a kept Request
        /// is outside the documented contract (see the class comment) in either mode.
        Request bodyScratchOwner;
        byte[] buffer = new byte[0];
        int pos;
        /// True while `buffer` is the thread's shared buffer rather than ours.
        boolean borrowed;
        /// The virtual-thread host this connection reads on; null in pool mode,
        /// where each pthread's buffer only ever serves the connection it blocks on.
        VtHost host;
        /// True once this request's header slices name positions in `buffer`.
        ///
        /// "Is anything still pointing at this buffer" is the question fill() has to
        /// answer before it lets go of a borrow, and "is there anything left to
        /// read" is NOT the same question -- see the comment there.
        boolean parsedFromBuffer;
        /// Where in `buffer` the head readRequest parsed last begins.
        int headStart;
        /// The last zero-copy read did not fill the buffer, so the socket is very
        /// likely empty: a virtual thread waits for the poller before reading again
        /// rather than spending a recv to learn EAGAIN. See fill().
        boolean drained;
        /// Read buffers of the host's that stay with this connection until its request
        /// is over; see keepBorrowed. Null until there is one.
        ArrayList kept;
        /// Between two requests: answered everything it was sent, waiting for more. Set
        /// and read on the connection's own host, which closes such a connection when
        /// the server stops. An exception out of that wait ends the connection.
        boolean awaitingRequest;

        /// Memoised request targets for this connection. See internTarget.
        /// Null until the connection's second distinct target: a connection
        /// that serves one request (no keep-alive) never memoises anything,
        /// and that one target is held in soleTarget instead of a table.
        private String[] targetCache;
        private String soleTarget;
        /// The Host value of the previous request on this connection.
        private String lastHost;

        /// The Host field as a String, the previous request's when the bytes are
        /// the same. A keep-alive client sends one Host for the life of the
        /// connection, and building it afresh was three of the five objects a
        /// small JSON request allocated (the String, its chars and their copy).
        /// One slot, not a table: a connection that alternates hosts is a proxy
        /// multiplexing virtual hosts, and it simply misses as it did before.
        String internHost(byte[] data, int start, int length) {
            String cached = lastHost;
            if (cached != null && cached.length() == length) {
                int iter = 0;
                while (iter < length
                        && cached.charAt(iter) == (char) (data[start + iter] & 0xff)) {
                    iter++;
                }
                if (iter == length) {
                    return cached;
                }
            }
            String fresh = asciiString(data, start, length);
            lastHost = length > MAX_CACHED_TARGET_BYTES ? null : fresh;
            return fresh;
        }

        String internTarget(byte[] data, int start, int length) {
            // NOTHING LONG GOES IN. The cache exists for a route asked for over and
            // over on one connection -- "/plaintext", "/json", "/api/notes/42" --
            // and every one of those is short. A target may be nearly
            // MAX_HEADER_BYTES though, and with one slot per hash a client sending
            // 64 distinct near-limit query strings fills all of them and the
            // connection then holds megabytes for as long as it stays open. That
            // needs no body at all, which is what makes it worse than the upload
            // retention releaseIdleMemory deals with: it is reached by a keep-alive
            // client that only ever sends request lines.
            //
            // Capped rather than cleared when idle: clearing would throw the
            // memoisation away on every keep-alive request, which is the case it
            // was measured to help.
            if (TARGET_CACHE_SLOTS == 0 || length > MAX_CACHED_TARGET_BYTES) {
                // Cache disabled (CN1_HTTP_TARGET_CACHE=0), for A/B measurement.
                // Guarded because the slot arithmetic below is a modulo, and a zero
                // size would divide by it rather than politely doing nothing.
                return asciiString(data, start, length);
            }
            if (targetCache == null) {
                if (sameTarget(soleTarget, data, start, length)) {
                    return soleTarget;
                }
                if (soleTarget == null) {
                    soleTarget = asciiString(data, start, length);
                    return soleTarget;
                }
                targetCache = new String[TARGET_CACHE_SLOTS];
                targetCache[targetSlot(soleTarget)] = soleTarget;
                soleTarget = null;
            }
            int hash = 0;
            for (int iter = 0 ; iter < length ; iter++) {
                hash = hash * 31 + data[start + iter];
            }
            int slot = (hash & 0x7fffffff) % TARGET_CACHE_SLOTS;
            String cached = targetCache[slot];
            if (cached != null && cached.length() == length) {
                int iter = 0;
                while (iter < length
                        && cached.charAt(iter) == (char) (data[start + iter] & 0xff)) {
                    iter++;
                }
                if (iter == length) {
                    return cached;
                }
            }
            String fresh = asciiString(data, start, length);
            // One entry per slot, overwritten on collision rather than chained:
            // two hot targets that collide would otherwise both miss forever, and
            // overwriting lets whichever is currently hot keep the slot.
            targetCache[slot] = fresh;
            return fresh;
        }

        private static boolean sameTarget(String cached, byte[] data, int start, int length) {
            if (cached == null || cached.length() != length) {
                return false;
            }
            for (int iter = 0 ; iter < length ; iter++) {
                if (cached.charAt(iter) != (char) (data[start + iter] & 0xff)) {
                    return false;
                }
            }
            return true;
        }

        /// The slot internTarget's hash gives a target already held as a
        /// String: the same sum over its chars, which are its bytes.
        private static int targetSlot(String target) {
            int hash = 0;
            for (int iter = 0 ; iter < target.length() ; iter++) {
                hash = hash * 31 + (byte) target.charAt(iter);
            }
            return (hash & 0x7fffffff) % TARGET_CACHE_SLOTS;
        }

        /// Where a response is assembled, reused for the life of the connection.
        ///
        /// The head used to be built with a StringBuilder, turned into a String and
        /// then encoded to bytes, and the body copied in after that -- four
        /// allocations per response, and the StringBuilder reallocating its char\[\]
        /// as it grew. An allocation census put char\[\] at 47% of ALL allocation in
        /// this server, and this path was most of it. Bytes go in directly now:
        /// the header field names are ASCII constants, and a status or a length is
        /// digits.
        byte[] out = new byte[1024];
        int outLength;
        /// Reused header slices: nameStart, nameLength, valueStart, valueLength.
        ///
        /// Handed to a Request BY REFERENCE, not copied -- and that is only safe
        /// because `buffer` is a fresh, exactly-sized array per fill, so each
        /// Request's `raw` is privately owned and immutable once parsed. The two are
        /// a pair: the slices name absolute offsets into that particular array.
        ///
        /// Anything that makes the buffer REUSABLE breaks the pair. Measured, with a
        /// capacity-plus-limit buffer in place of the per-fill array: a Request came
        /// back holding `raw.length=45` while its own slices named offsets 212 and
        /// 232, i.e. raw from one request and the slice table from a larger later
        /// one -- the shared table had been re-parsed under a Request still using it.
        /// The result was an ArrayIndexOutOfBoundsException in getHeader, thrown
        /// outside any try block, which killed the connection with no response
        /// written (~1 suite run in 2).
        ///
        /// TWO WRONG ANSWERS, so that a third attempt does not re-buy them. It is
        /// NOT two workers on one connection: a probe that reports a second thread
        /// entering serve() for a descriptor already inside it fired ZERO times on
        /// the build that fails (the same probe on the passing build proves nothing,
        /// which is how it was nearly mis-read). And it is not the slice table
        /// overflowing: slices.length was 64 against a headerCount of 3.
        ///
        /// THE ACTUAL CAUSE, and it is a property of the VM rather than of this
        /// class: a zero-copy buffer's LENGTH IS NOT STABLE. readIntoThreadBufferImpl
        /// hands back the same array object every call and mutates it in place --
        /// `a->length = (int)n` -- because a ParparVM array's length is a field in a
        /// struct the runtime owns. So the array reports ~100 bytes while its headers
        /// are parsed (slices at 39, 59, 69) and reports 40 after the same thread's
        /// next read, with the already-parsed slices left naming positions past the
        /// end. That is the 40-against-69 reading, and nothing moved: the length did.
        ///
        /// `available()` is written as `buffer.length - pos` for exactly this reason.
        /// It re-reads the length every time and therefore self-corrects. Caching it
        /// in a `limit` field -- which is what a reusable buffer needs -- is what
        /// breaks, and it breaks silently, as a truncated response rather than a
        /// wrong one.
        ///
        /// So a reusable buffer has to stop borrowing first: take a private array
        /// (whose length really is immutable) before anything caches a length or
        /// parses slices out of it. Sizing that copy is itself subject to the same
        /// trap, since buffer.length must be read before the next read mutates it.
        ///
        /// THAT WAS BUILT, AND IT IS NOT WORTH IT. With the length handled correctly
        /// the reusable buffer is correct -- 4 default plus 2 virtual-thread suite
        /// runs clean, against a naive version that failed within two -- and it buys
        /// NOTHING. Measured in virtual-thread mode, same 12s window and load:
        ///
        /// cycles per window   reuse 40, 40, 38     no reuse 41, 42, 41
        /// requests            2.69M, 2.63M, 2.56M  3.08M, 3.01M, 2.70M
        ///
        /// The collection RATE does not move, so this array is not a meaningful part
        /// of the ~340 bytes a request allocates, and the throughput came out lower
        /// in all three reps (arms were not interleaved, so treat that half loosely).
        /// The per-request read buffer is simply not where the allocation is: look
        /// for the bytes before removing an allocation on the assumption it matters.
        ///
        /// So removing the per-request byte\[\] is not just a capacity field: a Request
        /// has to own a consistent (raw, slices, headerCount) triple, re-based
        /// together or not at all.
        int[] slices = new int[64];
        /// Where a deferred JSON body is serialised, so its length is known before
        /// the head that must declare it is written. Reused like everything else
        /// here; the copy into the head buffer afterwards is a memcpy of a body
        /// small enough to share a packet with its headers.
        // Not final: an oversized one is REPLACED rather than carried, see
        // releaseIdleMemory. reset() only rewinds the length, which is the right
        // thing per request and the wrong thing across an idle wait.
        // Made on first use: only a deferred JSON response needs it, and a
        // connection that never sends one should not pay for it.
        ByteSink bodySink;

        ByteSink bodySink() {
            if (bodySink == null) {
                VtHost h = host;
                if (h != null && h.spareBodySink != null) {
                    bodySink = h.spareBodySink;
                    h.spareBodySink = null;
                    return bodySink;
                }
                bodySink = new ByteSink(512);
            }
            return bodySink;
        }

        void reset() {
            outLength = 0;
        }

        void ensure(int extra) {
            if (outLength + extra <= out.length) {
                return;
            }
            int size = out.length * 2;
            while (size < outLength + extra) {
                size *= 2;
            }
            byte[] grown = new byte[size];
            System.arraycopy(out, 0, grown, 0, outLength);
            out = grown;
        }

        /// ASCII only. Every caller passes a header name or a constant.
        void put(String ascii) {
            int n = ascii.length();
            ensure(n);
            for (int iter = 0 ; iter < n ; iter++) {
                out[outLength++] = (byte) ascii.charAt(iter);
            }
        }

        /// The content type, encoded once per connection rather than per response.
        ///
        /// put(String) walks charAt by charAt, and a handler hands back the same
        /// String instance every time -- a literal, or a constant on Response --
        /// so after the first response the bytes are already there. Identity, not
        /// equals: a handler that builds a fresh String per response simply keeps
        /// missing and pays what it paid before, and the cache is filled ONCE so
        /// that case cannot allocate per request either.
        private String ctKey;
        private byte[] ctBytes;

        void putContentType(String ct) {
            // ctBytes is tested for SpotBugs: ct is never null, so a match
            // implies the cache was filled, which it cannot prove.
            if (ct == ctKey && ctBytes != null) { //NOPMD CompareObjectsWithEquals - identity on purpose, see above
                System.arraycopy(ctBytes, 0, out, ensureAt(ctBytes.length), ctBytes.length);
                outLength += ctBytes.length;
                return;
            }
            // put() has already dereferenced ct: the caller passes it through
            // safeContentType, which never answers null.
            put(ct);
            if (ctKey == null) {
                ctKey = ct;
                ctBytes = asciiBytes(ct);
            }
        }

        /// Reserves `n` bytes and answers the offset they start at.
        private int ensureAt(int n) {
            ensure(n);
            return outLength;
        }

        void put(byte[] data, int offset, int length) {
            ensure(length);
            System.arraycopy(data, offset, out, outLength, length);
            outLength += length;
        }

        void put(int b) {
            ensure(1);
            out[outLength++] = (byte) b;
        }

        /// A non-negative number as ASCII digits, written in place.
        /// Integer.toString would allocate a String and its char\[\] -- per response,
        /// twice (the status and the content length).
        void putNumber(long value) {
            if (value < 0) {
                put("-");
                value = -value;
            }
            if (value == 0) {
                put('0');
                return;
            }
            int start = outLength;
            // Tried and REVERTED: an int fast path that sized the number with a
            // ternary chain instead of dividing to count digits. It looked like a
            // clear win on paper -- this was 2.1% of on-CPU time and a 64-bit
            // divide is tens of cycles -- but measured 6 of 8 interleaved reps
            // SLOWER, median about -3.7%. The likely reason is that a ten-way
            // ternary compiles to branchy operand-stack code here, which costs more
            // than the divisions it removes. Do not re-attempt without measuring on
            // an idle machine; the reps above were taken at load 17 and are weak
            // evidence, but there was no sign of a gain in any of them.
            long v = value;
            int digits = 0;
            while (v > 0) {
                digits++;
                v /= 10;
            }
            ensure(digits);
            outLength += digits;
            int at = outLength;
            while (value > 0) {
                out[--at] = (byte) ('0' + (int) (value % 10));
                value /= 10;
            }
            if (at != start) {
                // Unreachable unless the digit count and the loop disagree; the
                // buffer would be left with a hole rather than a short write.
                throw new IllegalStateException("digit count mismatch");
            }
        }

        Conn(int fd, long session) {
            this.fd = fd;
            this.session = session;
        }

        int available() {
            return buffer.length - pos;
        }

        /// The one Response handed to Request.respond on this connection. Null until
        /// a handler asks for it, so a handler that never does pays nothing.
        Response pooledResponse;


        /// Index into servedStripes for the host that owns this connection, or -1.
        int stripe = -1;

        /// The one Request served on this connection, re-pointed per request rather
        /// than reallocated. Response and Request were the whole of what /plaintext
        /// still allocated once the borrowed-buffer copy went: 88 and 80 bytes, one
        /// of each, every request.
        Request pooledRequest;

        /// The request currently parsed out of this connection's buffer, pooled or
        /// not, so detachPreservingOffsets can re-point it.
        Request liveRequest;

        /// The copying read's buffer, created by the first read that copies.
        ///
        /// A plaintext connection reads straight into its host's buffer and never
        /// needs one; TLS and a request spanning reads do. It used to be allocated
        /// for every connection up front, and 8KB is over the size the collector
        /// serves from its pages, so each one was a zeroed calloc held for the
        /// connection's whole life -- the larger part of what an idle keep-alive
        /// connection cost.
        private byte[] scratch;

        private byte[] scratch() {
            byte[] s = scratch;
            if (s == null) {
                s = new byte[READ_CHUNK];
                scratch = s;
            }
            return s;
        }

        /// Reads more. False at end of stream.
        boolean fill() throws IOException {
            if (borrowed && available() == 0 && !parsedFromBuffer) {
                // Nothing is left unread AND nothing has been parsed out of this
                // buffer, so this is the START of a new request on a kept-alive
                // connection and there is nothing to preserve: the previous request
                // was answered before the loop came back here. Just let go.
                //
                // The parsedFromBuffer half is load-bearing and was missing. An
                // empty buffer does NOT mean no request is in flight: a POST whose
                // headers arrive in one segment and whose body arrives in the next
                // reaches the body loop with the header block fully consumed, so
                // available() is 0 while the Request's slices still name positions
                // in this very buffer. Taking this branch there dropped the borrow,
                // skipped detachPreservingOffsets below, and let the next zero-copy
                // read overwrite the headers with the body -- after which
                // getHeader("connection") walked off the end of the array and the
                // AIOOBE killed the connection with no response written at all.
                //
                // That is a truncated reply, not a wrong one, so it showed up only
                // as a client-side timeout: transactionRollsBack failing 15.05s
                // (its own setSoTimeout) with status -1, and authGuardsMutatingRoutes
                // reading an empty body, about 2 full-suite runs in 6. It never
                // appeared under virtual threads because ZERO_COPY_READ is off
                // there, which is also why it survived the whole reactor rewrite.
                //
                // Copying here instead is what a first version did, and it put the
                // per-request byte[] straight back -- the linger means a worker
                // loops without handing the descriptor back, so `borrowed` was still
                // set on every subsequent request and each one copied the whole
                // buffer. The census said 223 bytes per request where it should have
                // said none, which is the only reason it was noticed.
                buffer = EMPTY_BODY;
                pos = 0;
                borrowed = false;
            } else if (borrowed) {
                // A second read WITHIN one request is about to overwrite the
                // thread buffer, and a Request parsed out of it holds SLICES into
                // exactly that memory. Copy first, preserving absolute offsets so
                // those slices stay valid.
                //
                // Found by BackendHttpIntegrationTest.transactionRollsBack, which
                // sends a body big enough to need two reads along with an
                // Authorization header: the second read landed on top of the header
                // and the request came back 401 instead of 400. A corrupted header
                // is the good version of this bug -- the same overwrite could just
                // as easily have served one request's bytes inside another's.
                detachPreservingOffsets();
            }
            if (ZERO_COPY_READ && available() == 0 && session == 0 && replay == null) {
                if (drained && !parsedFromBuffer && VirtualThread.isVirtual()) {
                    // The last read came back short, so the client had sent
                    // everything it had, and a keep-alive client sends its next
                    // request only after reading this answer. Park first: a read
                    // now would almost always answer EAGAIN and cost a syscall to
                    // say so. The poller is level-triggered, so bytes that did
                    // arrive meanwhile resume this thread at once. This is how
                    // tokio reads: a short read clears the socket's readiness.
                    drained = false;
                    if (!ServerSocket.parkUntilReadable(fd)) {
                        return false;
                    }
                }
                // The common case by far: nothing left over, so the bytes are read
                // into this thread's reusable buffer and parsed where they land --
                // no array allocated, nothing copied. The request is parsed out of
                // the same memory the kernel wrote into.
                //
                // The returned array's length is exactly what was read, so every
                // parser below that scans to buffer.length keeps working untouched.
                // That is only possible because the length of a ParparVM array is a
                // field in a struct we own; introducing a separate limit instead
                // would have meant auditing fifteen call sites, and one missed site
                // reads a previous request's bytes into this one's response.
                //
                // Plaintext only (session == 0): a TLS read decrypts through its
                // own path and does not hand back a buffer we own.
                evictOtherBorrower();
                byte[] direct = ServerSocket.readIntoThreadBuffer(fd, READ_CHUNK);
                if (direct == null) {
                    return false;
                }
                if (direct.length == 0) {
                    // Nothing ready on a non-blocking descriptor, which means two
                    // different things and only one of them is trouble.
                    //
                    // MIDWAY THROUGH a message it is not the peer leaving: the
                    // headers arrived in one packet and the body is still coming,
                    // and answering "closed" here dropped a valid upload. Those
                    // reads go to the copying path, which parks on EAGAIN and owns
                    // its buffer -- this one cannot park, because the storage is
                    // per HOST thread and another virtual thread's read would
                    // overwrite what this one is about to return.
                    //
                    // BETWEEN messages it is the ordinary quiet of a kept-alive
                    // connection, and reporting it as closed is how a worker is
                    // freed. Sending those to a parking read instead made the
                    // suite 2.4x slower and stopped shedsIdleConnections shedding
                    // anything -- the partial request sat until a deadline and was
                    // answered 408 rather than dropped.
                    //
                    // parsedFromBuffer is precisely that distinction, and it is
                    // already maintained for fill()'s benefit. Note a SPLIT header
                    // block needs nothing here: after the first partial read
                    // available() is non-zero, so it never takes this branch.
                    //
                    // ON A VIRTUAL THREAD the quiet is neither: nothing points into
                    // the thread buffer yet, so the thread parks until the poller
                    // reports bytes and reads again. Read first and wait only on
                    // EAGAIN is what Rust's and Go's servers do; the keep-alive loop
                    // used to call poll() before EVERY read instead -- one syscall
                    // per request more than either, measured as a third of ours --
                    // because this branch could not park.
                    if (parsedFromBuffer) {
                        return fillCopying();
                    }
                    if (!VirtualThread.isVirtual()) {
                        return false;
                    }
                    do {
                        if (!ServerSocket.parkUntilReadable(fd)) {
                            return false;
                        }
                        // The park ran other connections, and one may borrow now.
                        evictOtherBorrower();
                        direct = ServerSocket.readIntoThreadBuffer(fd, READ_CHUNK);
                        if (direct == null) {
                            return false;
                        }
                    } while (direct.length == 0);
                }
                drained = direct.length < READ_CHUNK;
                if (ZERO_COPY_MODE == 2) {
                    // Diagnostic bisection only -- see ZERO_COPY_MODE. Same read as
                    // mode 1, same heap array as mode 0, so whichever of the two the
                    // throughput follows is the one that costs.
                    byte[] owned = new byte[direct.length];
                    System.arraycopy(direct, 0, owned, 0, direct.length);
                    buffer = owned;
                    pos = 0;
                    borrowed = false;
                    return true;
                }
                buffer = direct;
                pos = 0;
                borrowed = true;
                if (host != null) {
                    host.borrower = this;
                }
                return true;
            }
            return fillCopying();
        }

        /// The copying read: into this connection's own scratch, then into a buffer
        /// sized for what is kept plus what arrived.
        ///
        /// Split out of fill() so the zero-copy path can defer to it when the
        /// descriptor has nothing ready. readFrom parks on EAGAIN for a virtual
        /// thread, which is the behaviour the shared-buffer read cannot safely have.
        private boolean fillCopying() throws IOException {
            byte[] scratch = scratch();
            int n = readSocket(scratch, 0, scratch.length);
            if (n <= 0) {
                return false;
            }
            int keep = available();
            byte[] grown = new byte[keep + n];
            System.arraycopy(buffer, pos, grown, 0, keep);
            System.arraycopy(scratch, 0, grown, keep, n);
            buffer = grown;
            pos = 0;
            borrowed = false;
            return true;
        }

        /// Reads until `needed` bytes are buffered, into ONE array sized for them.
        ///
        /// fill() grows by exactly what it just read, so a body arriving in
        /// scratch-sized pieces reallocated and recopied everything once per read:
        /// an 8MB upload over an 8KB buffer is about a thousand resizes and some 4GB
        /// of copying before the handler is even called, which a few concurrent
        /// uploads turn into the whole machine.
        ///
        /// When the total is known -- and for Content-Length it is -- the destination
        /// can be grown toward it in doublings, which is one copy of what was already
        /// buffered and an amortised one of the body.
        ///
        /// It is NOT allocated at `needed` up front, which is what this did first.
        /// Content-Length is a client's CLAIM, and believing it before a byte of the
        /// body has arrived means an unauthenticated client can make the server
        /// allocate 8MB by sending a header and then nothing at all: this loop holds
        /// that memory until the rate allowance below expires, and the connection
        /// ceiling is in the thousands, so a few dozen such requests are gigabytes.
        /// Growing as the bytes ARRIVE makes the memory track what was actually sent,
        /// which is the only figure a client cannot lie about. The doubling is what
        /// keeps that affordable -- growing by each read's size instead was the
        /// original defect here, about a thousand resizes and 4GB of copying for one
        /// 8MB upload.
        ///
        /// The invariant the rest of this class depends on is kept, because every
        /// growth is capped at `needed`: the last one allocates exactly that, so the
        /// array handed over is exactly `needed` long with every byte valid, and
        /// `buffer.length` still means "bytes readable". See the class comment for
        /// why a `limit` field is not the answer here.
        boolean fillTo(int needed) throws IOException {
            int keep = available();
            if (keep >= needed) {
                return true;
            }
            if (borrowed) {
                // BEFORE the compaction below, and before this parks waiting for
                // the body.
                //
                // fill() takes this copy before a second read within one request,
                // and the body path -- which is a second read within one request
                // -- never called it. It grows a private array and COMPACTS what
                // is left into it, while the Request's header slices still name
                // absolute positions in the borrowed one, so the connection moves
                // on and the request keeps reading the host's shared buffer. It
                // then parks for the rest of the body, which is precisely when the
                // host goes and reads another connection into that buffer.
                //
                // Measured, not reasoned: a POST whose head and body arrive in
                // separate packets, with one other request served in between,
                // answered with getHeader("X-Tag") == null where the same request
                // alone answered its own value. Every header, the path and the
                // method come out of the other client's bytes -- or vanish, since
                // the array's length is set per read.
                detachPreservingOffsets();
            }
            long charged = 0;
            try {
                // RESERVED before allocated, not after. The charge is what bounds
                // concurrent uploads, and a budget checked after the allocation
                // bounds nothing: every thread that reaches a growth boundary at the
                // same moment takes its memory first and finds out it was over the
                // limit second, so the peak is the number of threads times their
                // step, whatever the limit says. Reserving first makes the refusal
                // happen while the memory is still hypothetical. `charged` is
                // incremented in the same breath, so the finally below rolls the
                // reservation back even if the allocation itself fails.
                int first = Math.max(keep, Math.min(needed, BODY_CHUNK_BYTES));
                charged += first;
                if (http1UploadBytes.addAndGet(first) > MAX_HTTP1_UPLOAD_BYTES) {
                    throw new ProtocolException(503, "too many uploads in flight");
                }
                byte[] grown = new byte[first];
                System.arraycopy(buffer, pos, grown, 0, keep);
                int at = keep;
                // A RATE, not a deadline. The head gets a flat bound because it is small;
                // a body cannot, since 8 MiB over a slow mobile link is a real client and
                // any fixed wall-clock limit refuses it. But SO_RCVTIMEO restarts on
                // every successful read, so without something here a client declaring a
                // large Content-Length and sending one byte inside each window holds its
                // worker for as long as it likes -- and in pool mode, which is what TLS
                // uses, enough of those are the whole server. The allowance is what this
                // many bytes take at the floor rate, plus one socket timeout of slack, so
                // a slow upload that keeps making progress finishes and a dribble does not.
                long started = System.currentTimeMillis();
                long allowed = SOCKET_TIMEOUT_MILLIS
                        + (long) (needed - keep) * 1000L / MIN_BODY_BYTES_PER_SECOND;
                while (at < needed) {
                    if (System.currentTimeMillis() - started > allowed) {
                        throw new ProtocolException(408, "the request body did not arrive in time");
                    }
                    if (at == grown.length) {
                        // Doubling, capped at what was declared -- so the final growth
                        // lands exactly on `needed` and the invariant above holds.
                        int next = (int) Math.min((long) needed, (long) grown.length * 2);
                        // Reserved before allocated, for the reason above.
                        long growth = (long) next - grown.length;
                        charged += growth;
                        if (http1UploadBytes.addAndGet(growth) > MAX_HTTP1_UPLOAD_BYTES) {
                            throw new ProtocolException(503, "too many uploads in flight");
                        }
                        byte[] bigger = new byte[next];
                        System.arraycopy(grown, 0, bigger, 0, at);
                        grown = bigger;
                    }
                    // Exactly the shortfall, so a pipelined request behind this body stays
                    // in the socket for the next parse rather than being read into it.
                    int n = readSocket(grown, at, grown.length - at);
                    if (n <= 0) {
                        return false;
                    }
                    at += n;
                }
                buffer = grown;
                pos = 0;
                borrowed = false;
                return true;
            } finally {
                // Every path out: the body arrived, the peer went away, the
                // deadline passed, or the process was full. The charge covers
                // the READ -- on success the buffer becomes the connection's and
                // the request goes on to a handler, which is ordinary server
                // memory rather than an upload being held open.
                http1UploadBytes.addAndGet(-charged);
            }
        }

        // Give up the shared thread buffer before this connection can be taken by a
        // different worker.
        //
        // The buffer belongs to the THREAD, not the connection. Anything still
        // unread has to be copied somewhere this connection owns before the
        // descriptor goes back to the reactor: the next worker runs on another
        // thread whose buffer is different memory, and the thread that read these
        // bytes overwrites them on its next request.
        //
        // The copy happens only when bytes are actually left over -- the pipelining
        // case. The ordinary request-per-read path copies nothing.

        /// Reads the next `needed` body bytes into `spool` -- what is already
        /// buffered first, then the socket one block at a time -- so an upload of
        /// any size costs one block of heap. The same rate floor and in-flight
        /// budget as fillTo, which the block is charged against. Leaves anything
        /// past the body (a pipelined request) in the socket. False when the peer
        /// went away.
        boolean spoolTo(Spool spool, int needed) throws IOException {
            if (borrowed) {
                // Before anything moves: see fillTo.
                detachPreservingOffsets();
            }
            int keep = Math.min(available(), needed);
            if (keep > 0 && !spool.write(buffer, pos, keep)) {
                throw new ProtocolException(413, "request body too large");
            }
            pos += keep;
            int left = needed - keep;
            if (left == 0) {
                return true;
            }
            int block = Math.min(left, BODY_CHUNK_BYTES * 4);
            long charged = block;
            try {
                if (http1UploadBytes.addAndGet(block) > MAX_HTTP1_UPLOAD_BYTES) {
                    throw new ProtocolException(503, "too many uploads in flight");
                }
                byte[] chunk = new byte[block];
                long started = System.currentTimeMillis();
                long allowed = SOCKET_TIMEOUT_MILLIS + (long) left * 1000L / MIN_BODY_BYTES_PER_SECOND;
                while (left > 0) {
                    if (System.currentTimeMillis() - started > allowed) {
                        throw new ProtocolException(408, "the request body did not arrive in time");
                    }
                    int n = readSocket(chunk, 0, Math.min(chunk.length, left));
                    if (n <= 0) {
                        return false;
                    }
                    if (!spool.write(chunk, 0, n)) {
                        throw new ProtocolException(413, "request body too large");
                    }
                    left -= n;
                }
                return true;
            } finally {
                http1UploadBytes.addAndGet(-charged);
            }
        }

        /// Take a private copy of the whole borrowed buffer, keeping every index the
        /// same, so anything already parsed out of it (a Request's header slices)
        /// keeps pointing at the right bytes.
        ///
        /// Compacting here instead would be a subtle disaster: it moves the content
        /// to offset zero while the slices still name the old positions.
        void detachPreservingOffsets() {
            byte[] borrowedBuffer = buffer;
            byte[] owned = new byte[buffer.length];
            System.arraycopy(buffer, 0, owned, 0, buffer.length);
            buffer = owned;
            borrowed = false;
            // AND THE REQUEST WITH IT. A Request holds the array itself, not this
            // connection, so moving only `buffer` leaves it reading the borrowed
            // storage -- the copy is made precisely because something else is
            // about to write there. Offsets are unchanged, so re-pointing is the
            // whole of it.
            if (liveRequest != null && liveRequest.raw == borrowedBuffer) {
                liveRequest.raw = owned;
            }
        }

        /// Lets go of an oversized buffer this connection OWNS, and of the request
        /// that pointed into it, before it waits for the next one.
        ///
        /// releaseBorrowed below deals with the THREAD's buffer. This is the other
        /// half, and the one an upload reaches: a body bigger than what is already
        /// buffered grows a private array to fit, and the connection then keeps it.
        ///
        /// CN1_HTTP_MAX_UPLOAD_MB bounds what is IN FLIGHT, and the charge is
        /// dropped when the read completes -- correct, because by then it is this
        /// connection's memory rather than an upload still arriving, but it does
        /// mean the bound stops describing it. A kept-alive connection holds the
        /// whole body while it waits, and under virtual threads it waits for as long
        /// as the client cares to take, so connections that have each uploaded once
        /// and gone quiet hold far more than the in-flight bound ever allowed and
        /// nothing counts it.
        ///
        /// Holding the CHARGE across the wait instead would let idle connections
        /// refuse other people's uploads, which trades a memory problem for a
        /// liveness one. The memory is not needed: the response has been written,
        /// so nothing points into the buffer any more -- the same fact that lets
        /// parsedFromBuffer be cleared at the wait -- and fill() borrows the
        /// thread's buffer for the next request. This is the state a connection
        /// starts in.
        ///
        /// Nothing is dropped while bytes are still unread: a pipelined request
        /// sitting in this buffer is the next request, not residue.
        void releaseIdleMemory() {
            if (!borrowed && buffer.length > 0 && available() == 0) {
                buffer = EMPTY_BODY;
                pos = 0;
            }
            if (pooledRequest != null) {
                pooledRequest.releaseRetained();
            }
            // The RESPONSE side keeps peaks of its own. Both of these grow to fit
            // and never shrink, which is what makes them cheap per request and
            // expensive across an idle wait: one large JSON answer leaves the
            // connection holding it in the sink it was serialised into and again
            // in the head buffer it was copied to. Anything up to the combine
            // limit is the working size and is kept; past that it belonged to one
            // response that has already gone out.
            if (out.length > MAX_IDLE_BUFFER_BYTES) {
                out = new byte[1024];
                outLength = 0;
            }
            if (bodySink != null && bodySink.bytes().length > MAX_IDLE_BUFFER_BYTES) {
                // Under virtual threads the response has been written in full by
                // now (writeTo parks until it is), so nothing points into the
                // sink and the host may lend it to the next connection. Pool mode
                // has no host and keeps dropping it. Past MAX_SPARE_SINK_BYTES it
                // belonged to one outsized answer and is not worth keeping.
                VtHost h = host;
                int size = bodySink.bytes().length;
                if (h != null && !mayParkOutput && size <= MAX_SPARE_SINK_BYTES
                        && (h.spareBodySink == null || h.spareBodySink.bytes().length < size)) {
                    h.spareBodySink = bodySink;
                }
                bodySink = null;
            }
            if (pooledResponse != null) {
                pooledResponse.releaseRetained();
            }
        }

        /// Before this connection reads into the host's shared buffer, give the
        /// connection that still borrows it that one for good. See VtHost.borrower.
        private void evictOtherBorrower() {
            VtHost h = host;
            if (h == null) {
                return;
            }
            // Asked again after each: this virtual thread may be stopped in keepBorrowed, and
            // yet another connection borrow the buffer meanwhile.
            Conn other = h.borrower;
            while (other != null && other != this && other.borrowed) { //NOPMD CompareObjectsWithEquals - connections are compared by identity
                other.keepBorrowed();
                other = h.borrower;
            }
            h.borrower = null;
        }

        /// A pool-mode body gathered in the reactor (see collectBody), and the
        /// head+body bytes being parsed back from it once complete.
        BodyCollector collector;
        Replay replay;

        /// Unread bytes of a collected upload remain to be parsed.
        boolean hasReplayBytes() {
            return replay != null && !replay.spent();
        }
        /// The 100 Continue for the request being replayed has already gone out.
        boolean continueSent;
        /// Pool mode: a response the client has not taken yet (see Output).
        Output output;
        boolean outputClose;
        /// Set around the main response write: only there may it park.
        boolean mayParkOutput;
        /// Ownership of a pooled Conn across turns. A worker that takes it bumps
        /// turn; one that parks it records parkedTurn = turn BEFORE handing the
        /// descriptor to the reactor. The reactor may dispatch it to the next
        /// worker at once -- before this worker's cleanup runs -- so "is it still
        /// in parkedConns" is no test of ownership: the next owner may already
        /// have taken it out. parkedTurn >= my turn is: only this worker or a
        /// later owner can have written it, and a later owner exists only if
        /// this worker handed the Conn over.
        volatile int turn; //NOPMD AvoidUsingVolatile - written by the owning worker, read by the next
        volatile int parkedTurn; //NOPMD AvoidUsingVolatile - may be written by a later owner
        /// A StreamSink that overflowed and wants the streamed head written and
        /// a direct output handed to it instead of the writer being run.
        StreamSink streamTakeover;

        /// Every read of request bytes: the replay first, then the socket. A
        /// pool worker never waits for the rest of a TLS record -- with nothing
        /// decryptable the connection parks (ParkConnection) instead.
        int readSocket(byte[] target, int offset, int length) throws IOException {
            if (replay != null) {
                int n = replay.read(target, offset, length);
                if (n > 0) {
                    return n;
                }
                replay.close();
                replay = null;
            }
            if (parkable && session != 0) {
                int n = Tls.readNow(session, target, offset, length);
                if (n == Tls.WOULD_BLOCK) {
                    throw ParkConnection.INSTANCE;
                }
                return n;
            }
            return readFrom(fd, session, target, offset, length);
        }

        /// Releases a collected body and its replay: files, and the upload budget.
        void discardBody() {
            if (collector != null) {
                collector.close();
                collector = null;
            }
            if (replay != null) {
                replay.close();
                replay = null;
            }
            continueSent = false;
            if (output != null) {
                output.close();
                output = null;
            }
        }

        /// Leaves the host's read buffer with this connection until its request is over;
        /// the host reads into another one. See ServerSocket.keepThreadBuffer.
        ///
        /// For a virtual thread that stopped without asking to: at the end of its slice,
        /// or in an allocation that waited for the collector. A copy, which does for one
        /// that waits for its socket or a database, is not enough then. The code it was
        /// stopped in may hold the array itself -- asciiString allocates its characters
        /// first and then reads the bytes -- and would go on in whatever the next
        /// connection read there: a handler was given another client's header.
        void keepBorrowed() {
            if (kept == null) {
                // Room for all there ever is, the request's head and what was read last, so
                // that nothing below allocates. A reader that calls this for another
                // connection may be stopped right here, and that connection go on.
                ArrayList room = new ArrayList(4);
                if (!borrowed) {
                    return;
                }
                kept = room;
            }
            // A request whose body is read as it arrives can stop in many buffers. Only
            // the one its head is in is still needed: whoever reads a body looks at
            // `buffer` anew after each fill().
            for (int iter = kept.size() - 1 ; iter >= 0 ; iter--) {
                byte[] old = (byte[]) kept.get(iter);
                if (liveRequest == null || liveRequest.raw != old) { //NOPMD CompareObjectsWithEquals - whether the request still reads this very array
                    kept.remove(iter);
                    ServerSocket.returnThreadBuffer(old);
                }
            }
            kept.add(buffer);
            borrowed = false;
            ServerSocket.keepThreadBuffer();
        }

        /// Hands what keepBorrowed kept back to the host.
        ///
        /// What is unread in it is copied out first, while it is still kept and not
        /// `borrowed`: the allocation may stop this virtual thread for the collector,
        /// and the host would then keep the same buffer once more. The way back itself
        /// allocates nothing, so nothing comes in between.
        void returnKept() {
            List back = kept;
            if (back == null) {
                return;
            }
            int count = back.size();
            for (int iter = 0 ; iter < count ; iter++) {
                if (buffer == back.get(iter)) { //NOPMD CompareObjectsWithEquals - whether it is this very array that goes back
                    ownUnread();
                }
            }
            kept = null;
            for (int iter = 0 ; iter < count ; iter++) {
                ServerSocket.returnThreadBuffer((byte[]) back.get(iter));
            }
        }

        void releaseBorrowed() {
            if (!borrowed) {
                return;
            }
            ownUnread();
            borrowed = false;
        }

        /// Moves what is unread of `buffer` into an array of this connection's own.
        private void ownUnread() {
            int keep = available();
            if (keep > 0) {
                byte[] owned = new byte[keep];
                System.arraycopy(buffer, pos, owned, 0, keep);
                buffer = owned;
            } else {
                buffer = EMPTY_BODY;
            }
            pos = 0;
        }

        void write(byte[] data) throws IOException {
            writeTo(fd, session, data, 0, data.length);
        }
    }

    /// Serves one connection, releasing it even if the failure is an ERROR.
    ///
    /// Every catch below is `catch (Exception)`, and an Error is not one: a
    /// StackOverflowError out of a recursive parser, or an AssertionError from a
    /// handler, walks past all of them and leaves serveOne without reaching any
    /// drop(). By then the descriptor has been removed from its poller and is
    /// still in liveConnections, so nothing will ever close it -- one stranded
    /// socket per occurrence, and the process runs out of them. The Error itself
    /// is rethrown: this releases the connection, it does not pretend the failure
    /// did not happen.
    ///
    /// A wrapper rather than a try around the body, because the body has many
    /// returns and the point is that EVERY one of them is covered.
    /// Thrown out of a pooled head read when the client has stopped sending
    /// partway: the connection is parked with what it has, and the worker leaves.
    /// One preallocated instance, because it is control flow and thrown often.
    private static final class ParkConnection extends IOException {
        static final ParkConnection INSTANCE = new ParkConnection();

        private ParkConnection() {
            super("parked");
        }
    }

    /// Advances a pooled TLS handshake. True when the session is established and
    /// the caller serves on; false when the connection was parked or dropped.
    private boolean stepPooledHandshake(int fd) {
        Integer key = Integer.valueOf(fd);
        Long pending = (Long) pooledHandshakes.get(key);
        long handle;
        if (pending == null) {
            handle = tls.begin(fd);
            if (handle == 0) {
                drop(fd);
                return false;
            }
            pooledHandshakes.put(key, Long.valueOf(handle));
            pooledHandshakeDeadlines.put(key,
                    Long.valueOf(System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS));
        } else {
            handle = pending.longValue();
        }
        try {
            // serveOneRelease made it blocking; a step must never wait in OpenSSL.
            ServerSocket.setBlocking(fd, false);
        } catch (IOException err) {
            drop(fd);
            return false;
        }
        Long budget = (Long) pooledHandshakeDeadlines.get(key);
        long left = budget == null ? 0 : budget.longValue() - System.currentTimeMillis();
        if (left <= 0) {
            // handOff took the reactor deadline away before queueing this worker,
            // so the budget is checked here rather than trusted to have held.
            drop(fd);
            return false;
        }
        int step = Tls.step(handle, left);
        if (step == 1 && System.currentTimeMillis() > budget.longValue()) {
            drop(fd);
            return false;
        }
        if (step == 1) {
            // Moved, not copied: drop() closes whichever map holds the handle.
            pooledHandshakes.remove(key);
            pooledHandshakeDeadlines.remove(key);
            sessions.put(key, Long.valueOf(handle));
            return true;
        }
        Long deadline = (Long) pooledHandshakeDeadlines.get(key);
        if ((step != 2 && step != 3) || deadline == null
                || System.currentTimeMillis() >= deadline.longValue()) {
            drop(fd);
            return false;
        }
        // 3: the server's flight did not fit the send buffer. Parked for write
        // readiness under the same deadline, never polled for on this worker.
        parkPooled(fd, deadline.longValue(), step == 3 ? Reactor.WRITE : CONN_EVENTS);
        return false;
    }

    /// Parks a connection whose request head is only partly here, keeping the
    /// bytes and the head's deadline.
    /// Raw bytes for a parse to read back: a request head plus the body
    /// collectBody gathered for it, and anything pipelined behind that.
    private static final class Replay {
        private final Spool spool;
        private final InputStream in;
        private long left;

        Replay(Spool spool) {
            this.spool = spool;
            this.left = spool.length();
            this.in = spool.open(0, left);
        }

        int read(byte[] target, int offset, int length) throws IOException {
            int n = in.read(target, offset, length);
            if (n > 0) {
                left -= n;
            }
            return n;
        }

        /// True once every byte has been read back. The replay itself stays until
        /// a read finds it empty (it still marks the request being parsed as a
        /// replay, which must not start a second collection), but a spent one is
        /// no "bytes still buffered": treating it so skipped the readiness probe
        /// and sent the next read straight to the socket, blocking.
        boolean spent() {
            return left <= 0;
        }

        void close() {
            spool.close();
        }
    }

    /// A pool-mode request body being gathered in the reactor.
    ///
    /// The head was parsed and validated (limits, Expect) on a worker; then the
    /// raw head and every body byte go into a Spool -- heap up to the spool
    /// threshold, a file past it -- while the connection waits in the reactor
    /// between packets. Complete, the Conn is pointed at a Replay of it and the
    /// ordinary parser runs again with every byte already present, so it never
    /// waits on the client. Chunked framing is tracked just far enough to find
    /// the end (the parser re-validates it all on the replay).
    private static final class BodyCollector {
        final boolean chunked;
        final long declared;
        final long rawLimit;
        final boolean expectsContinue;
        final long started = System.currentTimeMillis();
        Spool raw;
        long bodyBytes;
        long charged;
        long diskCharged;
        boolean done;
        // chunked scanner: 0 size line, 1 data, 2 data CRLF, 3 trailer line start, 4 trailer line
        int state;
        long chunkLeft;
        long size;
        boolean extension;
        /// The previous framing byte was CR. Lines end at CRLF only, exactly as
        /// the parser that replays this reads them (indexOfCrLf): a collector
        /// that ended a line on a bare LF could declare the body complete where
        /// the parser was still looking for the CRLF -- past the replay, on the
        /// socket. Agreeing on framing keeps every completed replay parseable
        /// without another socket read.
        boolean cr;
        final long cap;
        long decoded;

        BodyCollector(boolean chunked, int declared, long cap, boolean expectsContinue) {
            this.chunked = chunked;
            this.cap = cap;
            this.declared = declared;
            // Chunk framing costs bytes the decoded cap does not see; a body
            // whose framing doubles it is an attack, not an upload.
            this.rawLimit = chunked ? cap + Math.max(64 * 1024, cap) : declared;
            this.expectsContinue = expectsContinue;
        }

        /// Moves the head and whatever body bytes are buffered off the Conn.
        void start(Conn conn) throws IOException {
            int headLength = conn.pos - conn.headStart;
            raw = new Spool(SPOOL_THRESHOLD, headLength + rawLimit + READ_CHUNK + 64L * 1024,
                    SPOOL_DIRECTORY);
            if (!raw.write(conn.buffer, conn.headStart, headLength)) {
                throw new ProtocolException(413, "request body too large");
            }
            int buffered = conn.available();
            accept(conn.buffer, conn.pos, buffered);
            conn.pos += buffered;
            conn.releaseBorrowed();
            conn.buffer = EMPTY_BODY;
            conn.pos = 0;
        }

        /// Takes bytes read off the socket. False once over a limit.
        void accept(byte[] data, int offset, int count) throws IOException {
            if (count <= 0) {
                return;
            }
            long heapBefore = Math.min(raw.length(), SPOOL_THRESHOLD);
            if (!raw.write(data, offset, count)) {
                throw new ProtocolException(413, "request body too large");
            }
            long heapAfter = Math.min(raw.length(), SPOOL_THRESHOLD);
            long disk = Math.max(0, raw.length() - SPOOL_THRESHOLD);
            if (disk > diskCharged) {
                long grow = disk - diskCharged;
                diskCharged = disk;
                if (http1UploadDiskBytes.addAndGet(grow) > MAX_HTTP1_UPLOAD_DISK_BYTES) {
                    throw new ProtocolException(503, "too many uploads in flight");
                }
            }
            // The heap part counts against the same in-flight upload budget the
            // blocking reader used, so many slow uploads cannot exhaust memory.
            if (heapAfter > heapBefore) {
                long grow = heapAfter - heapBefore;
                charged += grow;
                if (http1UploadBytes.addAndGet(grow) > MAX_HTTP1_UPLOAD_BYTES) {
                    throw new ProtocolException(503, "too many uploads in flight");
                }
            }
            if (done) {
                return;                 // pipelined bytes behind the body
            }
            if (!chunked) {
                bodyBytes += count;
                done = bodyBytes >= declared;
                return;
            }
            scan(data, offset, count);
            if (bodyBytes > rawLimit) {
                throw new ProtocolException(413, "chunked body too large");
            }
        }

        private void scan(byte[] data, int offset, int count) {
            int end = offset + count;
            int at = offset;
            while (at < end && !done) {
                if (state == 1) {
                    int take = (int) Math.min(chunkLeft, (long) (end - at));
                    at += take;
                    bodyBytes += take;
                    decoded += take;
                    chunkLeft -= take;
                    if (chunkLeft == 0) {
                        state = 2;
                        chunkLeft = 2;
                    }
                    continue;
                }
                byte b = data[at++];
                bodyBytes++;
                boolean lineEnd = b == '\n' && cr;
                cr = b == '\r';
                switch (state) {
                    case 0:
                        if (lineEnd) {
                            if (size == 0) {
                                state = 3;
                            } else if (size > cap - decoded) {
                                // The parser answers 413 from this size line
                                // alone; no reason to wait for the chunk.
                                done = true;
                            } else {
                                state = 1;
                                chunkLeft = size;
                            }
                            size = 0;
                            extension = false;
                        } else if (b == '\n') {
                            extension = true;   // bare LF: part of the line; the parser rejects it
                        } else if (b == ';') {
                            extension = true;
                        } else if (!extension && b != '\r' && b != ' ' && b != '\t') {
                            int digit = Character.digit((char) b, 16);
                            if (digit < 0 || size > (Long.MAX_VALUE >> 5)) {
                                done = true;    // malformed: the parser answers 400
                            } else {
                                size = size * 16 + digit;
                                if (size > rawLimit) {
                                    done = true;    // the parser answers 413
                                }
                            }
                        }
                        break;
                    case 2:
                        chunkLeft--;
                        if (chunkLeft == 0) {
                            state = 0;
                            cr = false;     // the parser checks these two bytes as a unit
                        }
                        break;
                    case 3:
                        if (lineEnd) {
                            done = true;
                        } else if (b != '\r') {
                            state = 4;
                        }
                        break;
                    default:
                        if (lineEnd) {
                            state = 3;
                        }
                        break;
                }
            }
        }

        /// The rate floor the blocking reader applied: the socket timeout plus
        /// one second per MIN_BODY_BYTES_PER_SECOND received.
        long deadline() {
            return started + SOCKET_TIMEOUT_MILLIS + bodyBytes * 1000L / MIN_BODY_BYTES_PER_SECOND;
        }

        void release() {
            if (charged > 0) {
                http1UploadBytes.addAndGet(-charged);
                charged = 0;
            }
            if (diskCharged > 0) {
                http1UploadDiskBytes.addAndGet(-diskCharged);
                diskCharged = 0;
            }
        }

        void close() {
            release();
            if (raw != null) {
                raw.close();
                raw = null;
            }
        }
    }

    /// Gathers what the client has sent of a pool-mode body without waiting for
    /// more. True when the body is complete and the Conn now replays it; false
    /// when the connection was parked or dropped.
    private boolean collectBody(Conn conn) {
        BodyCollector body = conn.collector;
        int fd = conn.fd;
        try {
            byte[] chunk = conn.scratch();
            while (!body.done) {
                if (System.currentTimeMillis() > body.deadline()) {
                    throw new ProtocolException(408, "the request body did not arrive in time");
                }
                int n;
                if (conn.session != 0) {
                    n = Tls.readNow(conn.session, chunk, 0, chunk.length);
                    if (n == Tls.WOULD_BLOCK) {
                        break;
                    }
                } else {
                    if (!ServerSocket.awaitReadable(fd, 0)) {
                        break;
                    }
                    n = ServerSocket.read(fd, chunk, 0, chunk.length);
                }
                if (n <= 0) {
                    conn.discardBody();
                    drop(fd);           // the client went away mid-body
                    return false;
                }
                body.accept(chunk, 0, n);
            }
        } catch (ProtocolException err) {
            conn.discardBody();
            writeStatusOnly(conn, err.status, err.getMessage());
            drop(fd);
            return false;
        } catch (IOException err) {
            conn.discardBody();
            drop(fd);
            return false;
        } catch (RuntimeException err) {
            conn.discardBody();
            drop(fd);
            return false;
        }
        trace("collect fd=" + fd + " body=" + body.bodyBytes + "/" + body.declared
                + " done=" + body.done + " raw=" + (body.raw == null ? -1 : body.raw.length()));
        if (!body.done) {
            conn.parkedTurn = conn.turn;
            parkedConns.put(Integer.valueOf(fd), conn);
            parkPooled(fd, body.deadline());
            return false;
        }
        body.release();
        conn.collector = null;
        conn.replay = new Replay(body.raw);
        body.raw = null;
        conn.continueSent = body.expectsContinue;
        try {
            if (conn.session == 0) {
                ServerSocket.setBlocking(fd, true);   // TLS stays non-blocking
            }
        } catch (IOException err) {
            conn.discardBody();
            drop(fd);
            return false;
        }
        return true;
    }

    /// Runs a streamed response's writer into a spool instead of the socket, so
    /// the writer finishes at its own speed and the client then takes the
    /// result at its own. Past streamSpoolBytes, or on an explicit flush(), it
    /// calls takeover() for a direct output, replays what it spooled into it
    /// and forwards the rest: those responses write to the client as before.
    /// HTTP/1 takes over at once (startsLive) and never spools here.
    abstract static class StreamSink extends OutputStream {
        private final Spool spool = new Spool(SPOOL_THRESHOLD, streamSpoolBytes, SPOOL_DIRECTORY);
        private final byte[] one = new byte[1];
        OutputStream direct;
        private boolean overflowed;
        /// Set when run() is over: the server's own close() then flushes nothing,
        /// since completion or abort already settled the direct output.
        private boolean finished;

        /// Writes the streamed head and returns the output the rest goes to.
        abstract OutputStream takeover() throws IOException;

        /// True: take over before the writer runs, so the body is sent live from
        /// its first byte. HTTP/1 does, through LiveOutput, which never waits on
        /// the client. Spooling there first turned every stream into a buffered
        /// Content-Length response: a large ZIP reached the client only once it
        /// was generated in full, and a client that cancelled still cost the
        /// server the whole spool, where a live stream stops at its next write.
        boolean startsLive() {
            return false;
        }

        /// BodyWriter's promise: closing the output flushes it. Live (HTTP/1
        /// always, HTTP/2 once taken over), that is a flush of the direct output.
        /// Spooled, there is nothing to push yet, and the spool must survive:
        /// run() turns it into the body after writeTo returns, and its own
        /// finally releases it. A writer in try-with-resources -- a ZIP writer --
        /// closes before returning, and disposing of the spool here lost the body.
        /// The final framing stays with the server's completion path.
        @Override
        public void close() throws IOException {
            if (overflowed && !finished) {
                direct.flush();
            }
        }

        /// True: the response is now a plain body or file. False: it overflowed
        /// and has been written out in full already.
        final boolean run(Response response) throws IOException {
            try {
                if (startsLive()) {
                    goDirect();
                }
                writeBody(response.bodyWriter, this);
                if (overflowed) {
                    if (direct instanceof LiveOutput) {
                        ((LiveOutput) direct).complete();
                    } else {
                        ((ResponseOutput) direct).complete();
                    }
                    return false;
                }
                response.bodyWriter = null;
                if (spool.isOnDisk()) {
                    long length = spool.length();
                    response.fileFd = spool.detachFd();
                    StaticFiles.countOpenFile();
                    response.fileOffset = 0;
                    response.fileLength = length;
                    response.body = null;
                } else {
                    response.body = spool.toBytes();
                    spool.close();
                }
                return true;
            } catch (IOException | RuntimeException failed) {
                if (direct instanceof LiveOutput) {
                    ((LiveOutput) direct).abort();
                }
                throw failed;
            } finally {
                finished = true;
                spool.close();
            }
        }

        @Override
        public void write(int value) throws IOException {
            one[0] = (byte) value;
            write(one, 0, 1);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            if (overflowed) {
                direct.write(data, offset, length);
                return;
            }
            if (spool.write(data, offset, length)) {
                return;
            }
            goDirect();
            direct.write(data, offset, length);
        }

        /// An explicit flush asks for the bytes to reach the client NOW -- an SSE
        /// event, a proxied chunk -- which a spool cannot do, so the response
        /// goes direct from here. On HTTP/2 a writer that never flushes is spooled
        /// whole; HTTP/1 is already direct (startsLive).
        @Override
        public void flush() throws IOException {
            if (!overflowed) {
                goDirect();
            }
            direct.flush();
        }

        private void goDirect() throws IOException {
            overflowed = true;
            direct = takeover();
            try (InputStream replay = spool.open()) {
                byte[] buffer = new byte[16384];
                int n;
                while ((n = replay.read(buffer)) > 0) {
                    direct.write(buffer, 0, n);
                }
            }
            spool.close();
        }
    }

    /// HTTP/1 pool mode: a streamed body sent live, as far as the socket takes
    /// it at each write and flush. What it does not take waits in a backlog
    /// spool (heap, then disk), so the writer never waits on the client; at the
    /// end the backlog becomes the connection's parked Output. Only a backlog
    /// past streamSpoolBytes -- a client that far behind its writer -- is
    /// written out blocking. A TLS retry after a partial record resends the
    /// same bytes from the same offset, never fewer, as OpenSSL requires.
    final class LiveOutput extends OutputStream {
        private final Conn conn;
        private final boolean chunked;
        private final byte[] frame = new byte[16384];
        private final byte[] one = new byte[1];
        private int count;
        private Spool backlog;
        private long backlogAt;
        private byte[] scratch;

        LiveOutput(Conn conn, boolean chunked) {
            this.conn = conn;
            this.chunked = chunked;
        }

        @Override
        public void write(int value) throws IOException {
            one[0] = (byte) value;
            write(one, 0, 1);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            while (length > 0) {
                int n = Math.min(length, frame.length - count);
                System.arraycopy(data, offset, frame, count, n);
                count += n;
                offset += n;
                length -= n;
                if (count == frame.length) {
                    flushFrame();
                }
            }
        }

        @Override
        public void flush() throws IOException {
            flushFrame();
            drain();
        }

        private void flushFrame() throws IOException {
            if (count == 0) {
                return;
            }
            if (chunked) {
                byte[] size = asciiBytes(Integer.toHexString(count) + "\r\n");
                emit(size, 0, size.length);
            }
            emit(frame, 0, count);
            if (chunked) {
                emit(CRLF_BYTES, 0, 2);
            }
            count = 0;
        }

        void emit(byte[] data, int offset, int length) throws IOException {
            if (backlog != null) {
                drain();
            }
            if (backlog == null) {
                int n = writeNow(conn, data, offset, length);
                offset += n;
                length -= n;
                if (length == 0) {
                    return;
                }
                backlog = new Spool(SPOOL_THRESHOLD, streamSpoolBytes, SPOOL_DIRECTORY);
                backlogAt = 0;
            }
            if (!backlog.write(data, offset, length)) {
                drainBlocking();
                HttpServer.this.writeTo(conn.fd, conn.session, data, offset, length);
            }
        }

        private void drain() throws IOException {
            if (scratch == null) {
                scratch = new byte[16384];
            }
            while (backlog != null) {
                int got = backlog.read(backlogAt, scratch);
                if (got == 0) {
                    backlog.close();
                    backlog = null;
                    return;
                }
                int n = writeNow(conn, scratch, 0, got);
                backlogAt += n;
                if (n < got) {
                    return;
                }
            }
        }

        private void drainBlocking() throws IOException {
            if (scratch == null) {
                scratch = new byte[16384];
            }
            while (backlog != null) {
                int got = backlog.read(backlogAt, scratch);
                if (got == 0) {
                    backlog.close();
                    backlog = null;
                    return;
                }
                HttpServer.this.writeTo(conn.fd, conn.session, scratch, 0, got);
                backlogAt += got;
            }
        }

        void complete() throws IOException {
            flushFrame();
            if (chunked) {
                emit(CHUNK_END_BYTES, 0, CHUNK_END_BYTES.length);
            }
            drain();
            if (backlog == null) {
                return;
            }
            Output rest = new Output();
            long length = backlog.length();
            if (backlog.isOnDisk()) {
                int fd = backlog.detachFd();
                StaticFiles.countOpenFile();
                rest.file(fd, backlogAt, length - backlogAt);
            } else {
                byte[] tail = backlog.toBytes(backlogAt, (int) (length - backlogAt));
                rest.add(tail, 0, tail.length);
                backlog.close();
            }
            backlog = null;
            conn.output = rest;
        }

        void abort() {
            if (backlog != null) {
                backlog.close();
                backlog = null;
            }
        }
    }

    private static final byte[] CRLF_BYTES = asciiBytes("\r\n");
    private static final byte[] CHUNK_END_BYTES = asciiBytes("0\r\n\r\n");

    /// A pool-mode response not yet taken by the client: the head, a body array
    /// and/or a file, written in order as the socket accepts them.
    private static final class Output {
        final Object[] arrays = new Object[2];
        final int[] offsets = new int[2];
        final int[] ends = new int[2];
        int count;
        int current;
        int fileFd = -1;
        long fileAt;
        long fileLeft;
        byte[] fileBuffer;
        int fileBufferAt;
        int fileBufferEnd;

        void add(byte[] data, int offset, int length) {
            if (length <= 0) {
                return;
            }
            arrays[count] = data;
            offsets[count] = offset;
            ends[count] = offset + length;
            count++;
        }

        void file(int fd, long offset, long length) {
            fileFd = fd;
            fileAt = offset;
            fileLeft = length;
        }

        void close() {
            if (fileFd >= 0) {
                StaticFiles.closeFile(fileFd);
                fileFd = -1;
            }
        }
    }

    private static int writeNow(Conn conn, byte[] data, int offset, int length) throws IOException {
        return conn.session != 0 ? Tls.writeNow(conn.session, data, offset, length)
                                 : ServerSocket.writeNow(conn.fd, data, offset, length);
    }

    /// Writes what the socket takes now. True when the whole response is out.
    private boolean drainOutput(Conn conn) throws IOException {
        Output out = conn.output;
        while (out.current < out.count) {
            int at = out.offsets[out.current];
            int end = out.ends[out.current];
            int n = writeNow(conn, (byte[]) out.arrays[out.current], at, end - at);
            out.offsets[out.current] = at + n;
            if (at + n < end) {
                return false;
            }
            out.arrays[out.current] = null;
            out.current++;
        }
        while (out.fileFd >= 0) {
            if (out.fileBufferAt == out.fileBufferEnd) {
                if (out.fileLeft == 0) {
                    out.close();
                    break;
                }
                if (out.fileBuffer == null) {
                    out.fileBuffer = new byte[64 * 1024];
                }
                int want = (int) Math.min(out.fileBuffer.length, out.fileLeft);
                int read = FileIo.pread(out.fileFd, out.fileBuffer, 0, want, out.fileAt);
                if (read <= 0) {
                    throw new IOException("could not read the response file");
                }
                out.fileAt += read;
                out.fileLeft -= read;
                out.fileBufferAt = 0;
                out.fileBufferEnd = read;
            }
            int n = writeNow(conn, out.fileBuffer, out.fileBufferAt,
                    out.fileBufferEnd - out.fileBufferAt);
            out.fileBufferAt += n;
            if (out.fileBufferAt < out.fileBufferEnd) {
                return false;
            }
        }
        return true;
    }

    /// Parks a connection until the client has room for more of its response.
    /// The deadline restarts at each park, i.e. on progress: a slow reader is
    /// served, one that has stopped reading is shed after the socket timeout.
    private void parkOutput(Conn conn) {
        int fd = conn.fd;
        conn.releaseBorrowed();
        conn.liveRequest = null;
        conn.parkedTurn = conn.turn;
        parkedConns.put(Integer.valueOf(fd), conn);
        try {
            publishAndArm(fd, System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS, Reactor.WRITE);
            trace("output parked fd=" + fd);
        } catch (IOException err) {
            drop(fd);
            return;
        }
        // stop() clears running BEFORE its snapshot of parked outputs, and the
        // Conn went in before this read: the snapshot claims it, or this does.
        if (!running && claimParkedConn(fd, conn)) {
            reactor.remove(fd);
            pooledDeadlines.remove(Integer.valueOf(fd));
            activeRequests.incrementAndGet();
            try {
                finishOutputForShutdown(conn);
            } finally {
                activeRequests.decrementAndGet();
            }
        }
    }

    /// Removes this exact Conn from parkedConns; false when another owner
    /// (the reactor's next worker, the sweep, shutdown) took it first.
    private boolean claimParkedConn(int fd, Conn conn) {
        synchronized (parkedConns) {
            if (parkedConns.get(Integer.valueOf(fd)) != conn) { //NOPMD CompareObjectsWithEquals - identity of the parked Conn
                return false;
            }
            parkedConns.remove(Integer.valueOf(fd));
            return true;
        }
    }

    /// When stop() began plus its drain window: how long a parked response may
    /// still take to reach its client.
    private volatile long outputDrainDeadline; //NOPMD AvoidUsingVolatile - written by stop(), read by workers

    /// Hands every response parked mid-write to a worker, counted as drain work.
    private void finishParkedOutputsForShutdown() {
        if (virtualThreads) {
            return;
        }
        List fds;
        synchronized (parkedConns) {
            fds = new ArrayList(parkedConns.keySet());
        }
        for (Object entry : fds) {
            Integer key = (Integer) entry;
            final Conn conn = (Conn) parkedConns.get(key);
            if (conn == null || conn.output == null || !claimParkedConn(key.intValue(), conn)) {
                continue;
            }
            reactor.remove(key.intValue());
            pooledDeadlines.remove(key);
            pendingWork.incrementAndGet();
            try {
                workers.execute(new Runnable() {
                    @Override
                    public void run() {
                        activeRequests.incrementAndGet();
                        pendingWork.decrementAndGet();
                        try {
                            finishOutputForShutdown(conn);
                        } finally {
                            activeRequests.decrementAndGet();
                        }
                    }
                });
            } catch (RuntimeException err) {
                pendingWork.decrementAndGet();
                conn.discardBody();
                drop(key.intValue());
            }
        }
    }

    /// Shutdown only: writes a parked response out until it is done or the
    /// drain window closes, then closes the connection. A worker may wait here
    /// -- the server accepts nothing more -- but no longer than the window.
    private void finishOutputForShutdown(Conn conn) {
        try {
            while (!drainOutput(conn)) {
                if (System.currentTimeMillis() >= outputDrainDeadline) {
                    break;
                }
                Thread.sleep(5);
            }
        } catch (IOException err) {
            // the client went away; nothing left to send it
        } catch (InterruptedException err) {
            Thread.currentThread().interrupt();
        } finally {
            conn.discardBody();
            drop(conn.fd);
        }
    }

    private void parkPartialHead(Conn conn) {
        int fd = conn.fd;
        conn.releaseBorrowed();
        // What the idle keep-alive path releases, released here too: a parked
        // Conn otherwise pins the previous exchange's request and buffers for
        // as long as it waits. The unread head bytes stay (available() > 0).
        conn.releaseIdleMemory();
        conn.liveRequest = null;
        long at = conn.headDeadline != 0 ? conn.headDeadline
                : System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS;
        conn.parkedTurn = conn.turn;
        parkedConns.put(Integer.valueOf(fd), conn);
        parkPooled(fd, at);
    }

    /// Hands a pool connection back to the reactor with an absolute deadline.
    private void parkPooled(int fd, long deadline) {
        parkPooled(fd, deadline, connEvents(fd));
    }

    /// Publishes a parked descriptor's deadline and registers it as ONE step
    /// under the deadline map's lock, which the sweep takes to claim an expired
    /// entry. Separately, the sweep could expire and close the connection
    /// between the two, and the registration then landed on whatever
    /// connection the kernel gave that number next.
    private void publishAndArm(int fd, long deadline, int events) throws IOException {
        synchronized (pooledDeadlines) {
            pooledDeadlines.put(Integer.valueOf(fd), Long.valueOf(deadline));
            reactor.add(fd, events);
        }
    }

    /// What a parked pool connection waits for: its next bytes, and -- when its
    /// TLS session stopped on output the socket would not take (Tls.readNow
    /// answers WOULD_BLOCK for both) -- room to send, so that output never
    /// waits on the client's next send and no worker polls for it.
    private int connEvents(int fd) {
        Object session = sessions.get(Integer.valueOf(fd));
        if (session instanceof Long && Tls.wantsWrite(((Long) session).longValue())) {
            return CONN_EVENTS | Reactor.WRITE;
        }
        return CONN_EVENTS;
    }

    private void parkPooled(int fd, long deadline, int events) {
        try {
            ServerSocket.setBlocking(fd, false);
            publishAndArm(fd, deadline, events);
            trace("parked fd=" + fd);
        } catch (IOException err) {
            drop(fd);
        }
    }

    private void serveOne(int fd) {
        try {
            serveOneRelease(fd);
        } catch (Error err) {
            drop(fd);
            throw err;
        }
    }

    private void serveOneRelease(int fd) {
        if (!virtualThreads) {
            if (!liveConnections.containsKey(Integer.valueOf(fd))) {
                // Dropped while the dispatch was queued: nothing here to serve.
                return;
            }
            Object parked = webSockets.get(Integer.valueOf(fd));
            if (parked != null) {
                // Not a new request: a websocket that was parked between turns.
                // Only if this reader claims it: the idle sweep or shutdown may
                // already own it, and then it is theirs to finish.
                if (parkedWebSockets.remove(Integer.valueOf(fd)) != null) {
                    resumeWebSocket(fd, (WebSocketSession) parked);
                }
                return;
            }
        }
        long session;
        try {
            // A POOL worker owns its descriptor and blocks on it: there is no one to
            // hand its host thread to. A virtual thread is the opposite, and blocking
            // here defeated the whole design -- readImpl reaches its park path only
            // when recv returns EAGAIN, which a blocking descriptor never does. So the
            // virtual thread never parked and the host OS thread sat in the kernel
            // until SO_RCVTIMEO. A load generator never shows this, because the bytes
            // are always already there; a client sending one byte per timeout pins a
            // host and starves every connection scheduled on it.
            //
            // A TLS session leaves the descriptor non-blocking in either mode once
            // the handshake is done (Tls.acceptImpl): its reads and writes wait
            // outside OpenSSL, parking on a virtual thread and polling against the
            // socket's own timeouts on a pool worker.
            boolean parking = virtualThreads;
            if (!parking && sessionOf(fd) == 0) {
                // Plaintext only. An ESTABLISHED TLS session stays non-blocking on
                // every pooled turn: Tls.readNow and Tls.writeNow call OpenSSL
                // without touching the mode, so on a blocking descriptor a partial
                // record held the worker in SSL_read and a slow reader held it in
                // SSL_write -- on every kept-alive request after the first.
                ServerSocket.setBlocking(fd, true);
            }
            if (tls != null && sessionOf(fd) == 0 && !virtualThreads) {
                // A POOL WORKER NEVER WAITS FOR THE CLIENT here: the handshake goes
                // as far as the bytes that arrived allow, and when it needs more the
                // descriptor goes back to the reactor and this worker to the pool.
                // Blocking here held a worker for the whole budget per client that
                // connected and said nothing -- scanners, probes, a radio waking --
                // and a few dozen of those starved every real request.
                if (!stepPooledHandshake(fd)) {
                    return;             // parked, or failed and dropped
                }
            }
            if (tls != null && sessionOf(fd) == 0) {
                // The handshake runs here, on the worker, because the descriptor is
                // blocking here and a handshake is several round trips. On the
                // reactor thread it would stall every other connection.
                // THE SAME WALL CLOCK THE REQUEST HEAD GETS, and for the same
                // reason: a client that drip-feeds is not a client this server
                // waits for. The head's deadline cannot cover this, because it is
                // only armed once the handshake has produced a session.
                long fresh = tls.accept(fd, SOCKET_TIMEOUT_MILLIS);
                if (fresh == 0) {
                    // Not a TLS client, or no common cipher. Ordinary traffic.
                    drop(fd);
                    return;
                }
                sessions.put(Integer.valueOf(fd), Long.valueOf(fresh));
            }
            session = sessionOf(fd);
            if (tls != null && Http2.ALPN.equals(Tls.negotiatedProtocol(session))) {
                // ALPN settled on h2, so this connection is framed, not textual,
                // for its whole life. There is no downgrade from here.
                serveHttp2(fd, session, null, 0);
                return;
            }
        } catch (IOException err) {
            drop(fd);
            return;
        } catch (RuntimeException err) {
            // Not only the I/O failing: a handshake that throws is a connection
            // this server cannot serve, and it must still give the descriptor back.
            drop(fd);
            return;
        }

        Conn conn = virtualThreads ? null : (Conn) parkedConns.remove(Integer.valueOf(fd));
        boolean resumed = conn != null;
        if (conn == null) {
            conn = new Conn(fd, session);
        }
        conn.parkable = !virtualThreads;
        int myTurn = conn.turn + 1;
        conn.turn = myTurn;         // only the worker that owns the Conn writes it
        try {
            serveConnection(fd, session, conn, resumed);
        } finally {
            // A collected body, its replay or a parked response belongs to this
            // Conn alone; unless this turn handed the Conn to the reactor, nothing
            // will read it again and its spool file would leak. Handed over, it is
            // the next owner's, which may already be draining it (see turn).
            if (virtualThreads || conn.parkedTurn < myTurn) {
                conn.discardBody();
            }
            // Nor does it read the host's buffer any more. Still down as its borrower, a
            // connection that had ended was made to keep that buffer by the next one to
            // read there, for ever: a buffer lost with every connection. Before the kept
            // ones go back, because the copy of what is unread can add this one to them.
            if (virtualThreads) {
                conn.releaseBorrowed();
            }
            conn.returnKept();
        }
    }

    private void serveConnection(int fd, long session, Conn conn, boolean resumed) {
        if (conn.output != null) {
            try {
                if (!drainOutput(conn)) {
                    parkOutput(conn);   // still more than the socket will take
                    return;
                }
            } catch (IOException err) {
                drop(fd);
                return;
            }
            conn.output = null;
            if (conn.outputClose) {
                drop(fd);
                return;
            }
            if (conn.available() == 0 && !conn.hasReplayBytes()) {
                // Done, nothing pipelined: an idle keep-alive connection again.
                try {
                    armConnection(fd, false);
                } catch (IOException err) {
                    drop(fd);
                }
                return;
            }
        }
        if (conn.collector != null && !collectBody(conn)) {
            return;                     // a body still arriving: parked again, or dropped
        }
        // Which stripe this connection's requests count into. Resolved once here
        // rather than per request: the owner cannot change for a live descriptor.
        if (virtualThreads && fd >= 0 && fd < vtOwnerByFd.length && servedStripes.length > 0) {
            int host = vtOwnerByFd[fd];
            if (host >= 0 && host * SERVED_STRIPE_STRIDE < servedStripes.length) {
                conn.stripe = host * SERVED_STRIPE_STRIDE;
            }
        }
        // Registered with the host that resumes this virtual thread, so advance()
        // can see to the read buffer if this connection stops mid-request. Same
        // thread as the reader, since the virtual thread runs on its own host.
        if (virtualThreads) {
            ownerOf(fd).setConn(fd, conn);
        }
        int served = 0;

        // Cleartext HTTP/2 by prior knowledge: a client that already knows the
        // server speaks h2 opens with the connection preface instead of a request
        // line. This is how gRPC talks over cleartext and how a load balancer that
        // terminated TLS talks to an origin, and it is the only way to reach h2
        // without ALPN.
        if (http2Sessions.containsKey(Integer.valueOf(fd))) {
            serveHttp2(fd, session, null, 0);
            return;
        }
        // CLEARTEXT ONLY, which is what "prior knowledge" means: over TLS the
        // protocol is ALPN's to decide and it was decided above. Sniffing the
        // preface on a TLS connection as well let a client negotiate HTTP/1.1 --
        // or offer no ALPN at all -- and then send the preface anyway, so a server
        // built with offerHttp2=false spoke h2 to whoever asked in the one way the
        // operator had turned off. RFC 9113 puts prior knowledge on the cleartext
        // side for exactly this reason.
        if (session == 0 && (!resumed || conn.sniffing)) {
            try {
                while (conn.available() < HTTP2_PREFACE.length) {
                    if (conn.headDeadline != 0 && System.currentTimeMillis() > conn.headDeadline) {
                        // Checked on every pass, not only when about to park: a
                        // ready descriptor can wait in the worker queue past it.
                        writeStatusOnly(conn, 408, "the request head did not arrive in time");
                        drop(fd);
                        return;
                    }
                    if (conn.parkable && conn.available() > 0
                            && !ServerSocket.awaitReadable(fd, PARK_PROBE_MILLIS)) {
                        // "P" alone matches both "PRI * HTTP/2.0" and "POST": wait
                        // for the rest in the reactor and resume the detection,
                        // under one deadline that a resume cannot extend.
                        conn.sniffing = true;
                        if (conn.headDeadline == 0) {
                            conn.headDeadline = System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS;
                        } else if (System.currentTimeMillis() > conn.headDeadline) {
                            writeStatusOnly(conn, 408, "the request head did not arrive in time");
                            drop(fd);
                            return;
                        }
                        parkPartialHead(conn);
                        return;
                    }
                    if (!conn.fill()) {
                        drop(fd);
                        return;
                    }
                    if (!startsWithPrefacePrefix(conn)) {
                        break; // definitely not h2; parse it as HTTP/1.1
                    }
                }
                conn.sniffing = false;
                if (conn.available() >= HTTP2_PREFACE.length && matchesPreface(conn)) {
                    byte[] rest = new byte[conn.available()];
                    System.arraycopy(conn.buffer, conn.pos, rest, 0, rest.length);
                    serveHttp2(fd, session, rest, rest.length);
                    return;
                }
            } catch (IOException err) {
                drop(fd);
                return;
            } catch (RuntimeException err) {
                // Named on its own rather than folded into a catch of Exception:
                // anything unchecked from the preface sniff drops this connection
                // exactly as a failed read does, and nothing else is swallowed.
                drop(fd);
                return;
            }
        }

        while (true) {
            Request request;
            try {
                request = readRequest(conn);
            } catch (ParkConnection park) {
                if (conn.collector == null) {
                    parkPartialHead(conn);
                    return;
                }
                if (!collectBody(conn)) {
                    return;             // parked in the reactor, or dropped
                }
                continue;               // complete: parse it again from the replay
            } catch (ProtocolException err) {
                trace("fd=" + fd + " rejected: " + err.getMessage());
                writeStatusOnly(conn, err.status, err.getMessage());
                drop(fd);
                return;
            } catch (ServerSocket.TimeoutException err) {
                // An idle client, not a fault. Shedding it is the point of the deadline.
                trace("fd=" + fd + " timed out");
                drop(fd);
                return;
            } catch (Exception err) {
                trace("fd=" + fd + " read failed: " + err);
                drop(fd);
                return;
            }
            if (request == null) {
                drop(fd); // the peer closed
                return;
            }

            request.peerFd = fd;
            request.overTls = tls != null;
            request.tlsSession = session;
            request.forwarded = forwardedHeaders;
            boolean keepAlive = wantsKeepAlive(request);
            // BEFORE the handler, or the generated router answers 404 for a path
            // it was never told carried a websocket. After wantsKeepAlive, so
            // nothing in the ordinary flow above moves.
            if (isUpgradeRequest(request)) {
                // The handshake is a request like any other and gets a span like
                // any other. Started before tryUpgrade, so the websocket router,
                // getSubprotocols and onOpen run inside it; tryUpgrade ends it once
                // the upgrade is done, and a refusal ends here with the status it
                // wrote. Returning before this point left every handshake, and
                // everything onOpen called out to, untraced.
                Span handshake = Tracing.startServer(request, tls != null, serverTracer);
                conn.writtenStatus = -1;
                boolean upgraded;
                try {
                    upgraded = tryUpgrade(conn, fd, session, request, handshake);
                } catch (RuntimeException err) {
                    Tracing.endServer(handshake, -1, err);
                    throw err;
                }
                if (upgraded) {
                    return;             // this connection is no longer HTTP
                }
                Tracing.endServer(handshake, conn.writtenStatus, null);
                // REFUSED, AND THE REFUSAL SAID `Connection: close`. Carrying on
                // to parse whatever the client pipelined behind the handshake
                // would execute a second request the server has already promised
                // not to serve -- so a bad handshake followed by a side-effecting
                // request would run that request. Honour what was written.
                drop(fd);
                return;
            }
            // Methods are case-sensitive, so this is an exact comparison.
            boolean headOnly = "HEAD".equals(request.getMethod());
            Response response;
            // From here to the end of the write is the request being in flight. Not
            // the whole of serveOne: that is the CONNECTION, which outlives this.
            inFlightRequests.incrementAndGet();
            SERVING_FD.set(Integer.valueOf(fd));
            // Null unless a tracer is installed. Started HERE, before the handler,
            // and read from the request now: the Request is reused by the next
            // one on this connection. Ended after the write, in the finally below,
            // so the span covers the response reaching the socket and a write that
            // fails is recorded as the failure it is.
            Span span = Tracing.startServer(request, tls != null, serverTracer);
            int sentStatus = -1;
            Throwable handlerError = null;
            try {
                try {
                    // A handler that threw past its MDC.remove left its context on
                    // this thread; the next request must not log under it.
                    com.codename1.backend.log.MDC.clear();
                    response = handled(request);
                    if (response == null) {
                        response = fallback(request, 404, "not found");
                    }
                } catch (ResponseStatusException chosen) {
                    // The handler chose this answer. Below 500 it is not a
                    // failure of the handler: nothing is logged and the span
                    // is not marked as an error.
                    if (chosen.getStatus() >= 500) {
                        handlerFailed(chosen);
                        handlerError = chosen;
                    }
                    response = fallback(request, chosen.getStatus(), chosen.getReason());
                } catch (Throwable err) {
                    rethrowIfFatal(err);
                    handlerFailed(err);
                    handlerError = err;
                    response = fallback(request, 500, "internal error");
                }
                // A deferred JSON body is rendered HERE, into the connection's
                // reusable buffer the writer then sends from, rather than inside
                // the write: rendering runs the application's own code -- a
                // Json.Writable, a generated codec refusing a cycle -- and a throw
                // there is the handler's failure, owed a 500. Thrown from inside
                // the write it dropped the connection with nothing sent.
                if (response.hasDeferredJson) {
                    try {
                        conn.bodySink().reset();
                        response.writeDeferredJson(conn.bodySink());
                    } catch (Throwable err) {
                        rethrowIfFatal(err);
                        handlerFailed(err);
                        handlerError = err;
                        response = fallback(request, 500, "internal error");
                    }
                }
                if (!running) {
                    // Stopping: this is the connection's last answer, and saying so
                    // keeps the client from sending a request nobody will read.
                    keepAlive = false;
                }
                // Read before the write: writing releases what the Response held.
                int status = response.status;
                try {
                    boolean http11 = !"HTTP/1.0".equals(request.getVersion());
                    if (response.bodyWriter != null && !http11) {
                        keepAlive = false;
                    }
                    conn.mayParkOutput = conn.parkable;
                    try {
                        writeResponse(conn, fd, session, response, keepAlive, headOnly, http11);
                    } finally {
                        conn.mayParkOutput = false;
                    }
                    sentStatus = status;
                    if (conn.stripe >= 0) {
                        servedStripes[conn.stripe]++;      // single writer: this host
                    } else {
                        requestsServed.incrementAndGet();  // reactor mode, no stripes
                    }
                } catch (IOException | RuntimeException err) {
                    trace("fd=" + fd + " write failed: " + err);
                    drop(fd);
                    return;
                }
            } finally {
                // The exchange is over however it ended, so a spooled body's
                // file goes now rather than when the next request arrives.
                request.release();
                inFlightRequests.decrementAndGet();
                SERVING_FD.set(null);
                if (span != null) {
                    Tracing.endServer(span, sentStatus, handlerError);
                }
                conn.returnKept();
            }
            if (conn.output != null) {
                // The client has not taken the whole response yet.
                conn.outputClose = !keepAlive;
                parkOutput(conn);
                return;
            }
            if (!keepAlive) {
                drop(fd);
                return;
            }
            if (conn.available() > 0 || conn.hasReplayBytes()) {
                // A pipelined request is already in the buffer, or in the replay
                // of a collected upload (cleared at its last byte, so non-null
                // means unread bytes). Served now, never yielded for fairness:
                // the yield below re-arms for socket input only, and the turn's
                // cleanup would discard the replay with the request in it.
                continue;
            }
            // The burst cap is a fairness backstop for a POOL: it stops one worker
            // monopolising a shared thread. A virtual thread owns its connection
            // and parking costs nobody anything, so there is nothing to be fair
            // to -- and breaking here would be worse than pointless, because in
            // this mode the loop's exit path closes the connection. That is a
            // healthy keep-alive connection dropped every 256 requests, which the
            // client sees as a mid-stream close: 446833 write errors against
            // 164307 requests at four connections, and it made every earlier
            // virtual-thread measurement an underestimate.
            served++;
            if (served >= KEEPALIVE_BURST_LIMIT) {
                if (virtualThreads) {
                    // Step aside rather than close. A virtual thread under a load
                    // generator never runs out of bytes, so it never parks on its
                    // own and would hold this host thread for as long as the
                    // client kept talking -- with fewer hosts than connections the
                    // rest starve, measured as two hosts serving two of sixty four.
                    // Breaking here instead is worse still, because in this mode
                    // the exit path CLOSES the connection: 446833 write errors
                    // against 164307 requests, a healthy keep-alive connection
                    // dropped every 256 requests.
                    served = 0;
                    conn.releaseBorrowed();
                    VirtualThread.yieldNow();
                    continue;
                }
                break;                          // fairness backstop; see the constant
            }
            // On a virtual thread there is nothing to be fair TO: parking releases
            // the host thread immediately, so holding the connection costs no one
            // anything and handing it back would only add a poller round trip per
            // request.
            if (!virtualThreads && pendingWork.get() > 0
                    && workerCount - activeRequests.get() <= pendingWork.get()) {
                // Hand back only when something is actually waiting AND there are
                // not enough idle workers for it -- the case where holding this
                // connection denies service to another. With nothing waiting, or
                // with a spare worker for whoever is, holding costs nobody
                // anything. Testing the idle count alone is wrong in the most
                // common configuration of all: with connections == workers every
                // worker is busy and nothing is queued, so "idle <= pending" reads
                // 0 <= 0 and hands the connection back on every single request,
                // which is the behaviour the linger exists to avoid.
                //
                // Breaking on "anything is waiting at all" was the first attempt and
                // it is too blunt: with 128 workers and 64 connections every worker
                // handed its connection back on every request even though half the
                // pool was idle, and throughput did not move (123k at 16 workers,
                // 126k at 128). The pool size only buys anything if a spare worker
                // actually lets a connection stay put.
                break;
            }
            // Wait briefly for the next request rather than going round the poller
            // for it. See KEEPALIVE_LINGER_MILLIS.
            //
            // With the workers polling, the linger waits ZERO milliseconds: it
            // still asks whether the next request has already arrived, because
            // answering a pipelined request on the spot is free, but it never
            // BLOCKS waiting for one. Two reasons, and they are the reasons the
            // linger exists at all:
            //
            //  - What it buys is avoiding the handback, and in this mode the
            //    handback is one epoll_ctl with no wake and no queue. There is
            //    almost nothing left to avoid.
            //  - What it costs is much higher here. A lingering worker is not
            //    polling, so with fewer workers than connections it withholds the
            //    poller itself. In the dispatching mode a lingering worker only
            //    withheld itself, because a separate thread went on polling.
            //
            // This is what Go does: read optimistically, park on EAGAIN
            // (internal/poll.FD.Read). The park is what re-arming is here.
            // -1 on a virtual thread: wait for the next request for as long as the
            // client cares to take. That is not a blocked thread, it is a parked
            // virtual thread costing a stack and nothing else, which is exactly
            // the resource an idle keep-alive connection should cost.
            int linger = virtualThreads ? -1 : KEEPALIVE_LINGER_MILLIS;
            // (An unread replay never reaches here: it is served by the continue
            // above.)
            if (virtualThreads || linger > 0 || Tls.pending(session) > 0) {
                boolean more;
                // BEFORE THE WAIT, not after it. Under virtual threads this parks
                // until the client sends something, which may be never, and an
                // upload's buffer would sit here for all of it.
                conn.releaseIdleMemory();
                try {
                    // A readiness wait rather than a timed read: it is one syscall
                    // and it leaves the receive deadline alone, so the request this
                    // is waiting for still gets the full one when it arrives.
                    // Setting and restoring SO_RCVTIMEO around each wait did work,
                    // and cost four setsockopt per request -- 15% of syscall time.
                    //
                    // Not on a virtual thread: there fill() reads straight away and
                    // parks only when nothing has arrived, so asking first would be
                    // a syscall per request spent learning what the read learns.
                    // Decrypted bytes OpenSSL already holds never make the socket
                    // readable, so a TLS connection asks the session first: a
                    // pipelined request in the same record would otherwise wait
                    // here, or on the poller, until the client sent something else.
                    if (!virtualThreads && !conn.hasReplayBytes() && Tls.pending(session) == 0
                            && !ServerSocket.awaitReadable(fd, Math.max(0, linger))) {
                        break;                  // quiet client; the poller can have it
                    }
                    // The request this buffer was parsed from has been ANSWERED,
                    // so nothing points into it any more and the borrow can be
                    // dropped rather than copied.
                    //
                    // Without this, fill() below sees parsedFromBuffer still set
                    // from the request just served, reads that as "midway through a
                    // request", and takes detachPreservingOffsets -- a full copy of
                    // the borrowed buffer on EVERY keep-alive request. Measured on
                    // /plaintext under virtual threads: 1989689 detaches against
                    // 2000000 reads, one 97-byte array per request, 37% of
                    // everything the route allocated. The zero-copy read was
                    // working perfectly and handing the saving straight back here.
                    //
                    // The flag's real job is the SECOND read within one request (a
                    // body arriving after its headers), where slices into this
                    // array are live and the copy is required. That case is
                    // untouched: readRequest clears the flag on entry and raises it
                    // once the header block is parsed, so it is set exactly across
                    // the window where a Request exists. This point is outside that
                    // window by construction -- the handler has returned and the
                    // response is on the wire.
                    conn.parsedFromBuffer = false;
                    conn.awaitingRequest = true;
                    more = conn.fill();
                    conn.awaitingRequest = false;
                } catch (ParkConnection park) {
                    break;                  // half a TLS record: the poller can have it
                } catch (IOException err) {
                    drop(fd);
                    return;
                }
                if (more) {
                    continue;
                }
                // Readable but nothing came: the peer closed.
                drop(fd);
                return;
            }
            break; //NOPMD AvoidBranchingStatementAsLastInLoop - every path that serves another request continues explicitly above
        }
        // Before the descriptor can be taken by another worker: the read buffer
        // belongs to THIS thread and the next request on it will overwrite these
        // bytes. Must come before reactor.add, not after -- the moment the fd is
        // registered, another worker can pick it up.
        conn.releaseBorrowed();
        // The same reason, for the other way a connection goes quiet: handed back
        // to the poller, it waits there with everything it was holding.
        conn.releaseIdleMemory();
        try {
            // Back to the poller for the next request on this connection. Both
            // epoll_ctl and kevent are safe to call from this thread.
            //
            // Never reached on a virtual thread: every break above is taken only
            // by pooled workers, and a virtual thread leaves the loop by returning
            // once the connection is finished. It parks where it waits instead.
            ServerSocket.setBlocking(fd, false);
            armConnection(fd, false);
        } catch (IOException err) {
            drop(fd);
        }
    }

    /// How many handlers of ONE HTTP/2 connection may run at the same time
    /// (issue 6456), streamed bodies still being written included. The
    /// connection's turn keeps up to this many streams in flight and takes the
    /// next as each is answered. nghttp2 already caps the streams a peer may
    /// open at SETTINGS_MAX_CONCURRENT_STREAMS -- this caps the share of the
    /// server one connection's streams take; see [#http2StreamParallelism].
    ///
    /// `cn1.http2.stream.parallelism` in the application's configuration, or
    /// the CN1_HTTP2_STREAM_PARALLELISM variable it maps to; Backend passes it
    /// in through [#configureHttp2StreamParallelism] before the server starts.
    ///
    /// Deliberately per connection, not a server-wide admission limit: an
    /// HTTP/1.1 client opening as many connections gets as many handlers at
    /// once, so a server-wide cap here would only make HTTP/2 the slower
    /// protocol. What a handler waits on is bounded where it is shared -- a
    /// DbPool borrower beyond the pool parks its virtual thread, holding no
    /// host -- and in pool mode the workers themselves are the bound.
    private static int http2StreamParallelismSetting =
            envInt("CN1_HTTP2_STREAM_PARALLELISM", 32);

    /// [#http2StreamParallelismSetting] as it was when THIS server was made. The
    /// turns read this, never the static: a second server configured later --
    /// or one whose bind then failed -- must not change the limit of one that
    /// is already serving.
    private final int http2ParallelismAtStart;

    /// Sets [#http2StreamParallelismSetting] for the server about to start; a
    /// value below one (not configured) restores the default, so a setting
    /// never outlives the Backend that made it.
    /// Called before a server starts, which publishes it to the turns.
    static void configureHttp2StreamParallelism(int streams) {
        http2StreamParallelismSetting = streams >= 1 ? streams
                : envInt("CN1_HTTP2_STREAM_PARALLELISM", 32);
    }

    /// [#http2StreamParallelismSetting], and in pool mode never more than half
    /// the pool: a proxy multiplexing hundreds of clients onto a few connections
    /// must not let one connection take every worker from the others. At least
    /// one, which is the old serial behaviour.
    private int http2StreamParallelism() {
        int limit = Math.max(1, http2ParallelismAtStart);
        if (!virtualThreads) {
            limit = Math.min(limit, Math.max(1, workerCount / 2));
        }
        return limit;
    }

    /// One HTTP/2 stream's handler, run away from its connection's turn so the
    /// streams of one connection are served concurrently (issue 6456).
    ///
    /// It touches the Request and the application ONLY. Everything that calls
    /// into nghttp2 or the TLS session -- validating the stream before, and
    /// submitting the response after -- stays on the turn, which owns both and
    /// is the only thread that may call into them.
    private final class H2Exchange implements Runnable {
        final Http2.Stream stream;
        final Request request;
        private final int fd;
        /// Written by whichever thread ran the handler, read by the turn only after
        /// it has seen `state` reach FINISHED (an atomic, so the writes are visible).
        Response response;
        Span span;
        Throwable handlerError;
        /// A fatal error the handler let out (see rethrowIfFatal); rethrown on the
        /// turn, which is where it escaped before handlers moved off it.
        Throwable escaped;
        /// 0 unclaimed, 1 running, 2 finished. Claimed by CAS: the turn runs an
        /// exchange no worker has started rather than waiting behind a busy pool,
        /// so a saturated pool degrades to the old serial order, never a deadlock.
        private final java.util.concurrent.atomic.AtomicInteger state =
                new java.util.concurrent.atomic.AtomicInteger();

        /// When it was handed to the pool; see runUnclaimedHttp2Exchange.
        final long dispatchedAt = System.currentTimeMillis();
        /// What wakes the turn when the handler is done.
        private final H2Wake wake;

        H2Exchange(Http2.Stream stream, Request request, int fd, H2Wake wake) {
            this.stream = stream;
            this.request = request;
            this.fd = fd;
            this.wake = wake;
        }

        @Override
        public void run() {
            if (!state.compareAndSet(0, 1)) {
                return;                 // the turn or another runner has it
            }
            try {
                execute();
            } catch (Throwable fatal) {
                // Carried to the turn and rethrown there.
                escaped = fatal;
            } finally {
                state.set(2);
                // After FINISHED, so a turn that wakes sees it; before SETTLED, so
                // the turn never closes the wake pipe this write is about to use.
                try {
                    wake.signal();
                } finally {
                    wake.outstanding.decrementAndGet();
                    state.set(3);
                }
            }
        }

        private void execute() {
            SERVING_FD.set(Integer.valueOf(fd));
            SERVING_H2.set(Boolean.TRUE);
            // The HTTP/1 path's span, for the same reasons. Started on the thread
            // that runs the handler, so the handler sees it as current; it stops
            // being current when the handler is done, and ENDS when its stream
            // closes (see http2Spans). server.address is set here as for HTTP/1:
            // :authority was copied into these headers as "host", which is what
            // startServer reads.
            span = Tracing.startServer(request, tls != null, serverTracer);
            try {
                // A handler that threw past its MDC.remove left its context on
                // this thread; the next request must not log under it.
                com.codename1.backend.log.MDC.clear();
                try {
                    response = handled(request);
                    if (response == null) {
                        response = fallback(request, 404, "not found");
                    }
                } catch (ResponseStatusException chosen) {
                    // The handler chose this answer. Below 500 it is not a
                    // failure of the handler: nothing is logged and the span
                    // is not marked as an error.
                    if (chosen.getStatus() >= 500) {
                        handlerFailed(chosen);
                        handlerError = chosen;
                    }
                    response = fallback(request, chosen.getStatus(), chosen.getReason());
                } catch (Throwable err) {
                    rethrowIfFatal(err);
                    handlerFailed(err);
                    handlerError = err;
                    response = fallback(request, 500, "internal error");
                }
                // Rendered now for the same reason as on HTTP/1: a deferred JSON
                // body runs the application's code, and a throw there is a 500.
                if (response.hasDeferredJson) {
                    try {
                        response.serializeDeferredJson();
                    } catch (Throwable err) {
                        rethrowIfFatal(err);
                        handlerFailed(err);
                        handlerError = err;
                        response = fallback(request, 500, "internal error");
                    }
                }
            } finally {
                Tracing.leave(span);
                SERVING_FD.set(null);
                SERVING_H2.set(null);
            }
        }

        /// The handler's outcome can be read.
        boolean finished() {
            return state.get() >= 2;
        }

        /// Nothing will touch the turn's wake target on this exchange's behalf.
        boolean settled() {
            return state.get() == 3;
        }

        /// Marks an exchange no thread has started as settled without running it,
        /// and answers whether it was such an exchange.
        boolean cancel() {
            return state.compareAndSet(0, 3);
        }
    }

    /// How many bytes a streamed HTTP/2 body may have queued between its writer
    /// and the turn before the writer waits. Bounds the memory one stream holds
    /// for a client that reads slowly; a writer that waits is parked (a virtual
    /// thread) or sleeping (a pool worker), never the turn.
    private static final int HTTP2_PIPE_BYTES = 256 * 1024;

    /// A streamed HTTP/2 response body, written by its BodyWriter on a thread of
    /// its own and handed to the turn as chunks. Only the turn touches the
    /// session: the writer side only queues, and wakes the turn through the
    /// connection's H2Wake. Settles like an exchange -- `state` 0 queued,
    /// 1 running, 3 settled -- but is NOT counted in `wake.outstanding`: an
    /// event stream's writer can sit in its own code between events for as long
    /// as it likes, where it never sees `cancelled`, and a connection that ends
    /// must not wait for it. Instead the turn DETACHES a pipe it gives up on
    /// (under `lock`, so no signal is in flight to a wake target being closed)
    /// and whichever side finishes last releases the request, exactly once.
    private static final class H2Pipe extends OutputStream implements Runnable {
        final int streamId;
        final Request request;
        private final Response response;
        private final int fd;
        /// Null once the turn has detached; guarded by `lock`.
        private H2Wake wake;
        private final Object lock = new Object();
        private final java.util.concurrent.atomic.AtomicInteger inFlight;
        private final java.util.concurrent.atomic.AtomicBoolean released =
                new java.util.concurrent.atomic.AtomicBoolean();
        /// When the turn handed it to the pool, for the start deadline.
        final long dispatchedAt = System.currentTimeMillis();
        private final java.util.LinkedList chunks = new java.util.LinkedList();
        /// Bytes in `chunks`; guarded by `chunks`.
        private int queued;
        private final byte[] buffer = new byte[16384];
        private int count;
        final java.util.concurrent.atomic.AtomicInteger state =
                new java.util.concurrent.atomic.AtomicInteger();
        /// 0 still writing, 1 the writer completed, 2 it failed.
        final java.util.concurrent.atomic.AtomicInteger outcome =
                new java.util.concurrent.atomic.AtomicInteger();
        /// Set by the turn: the stream is gone (reset, or the connection is
        /// ending). The writer's next write throws StreamCancelledException.
        final java.util.concurrent.atomic.AtomicBoolean cancelled =
                new java.util.concurrent.atomic.AtomicBoolean();
        /// Turn-only: END_STREAM has been submitted.
        boolean endSent;
        /// Turn-only: when the peer last took anything, for the stall deadline.
        long lastProgress = System.currentTimeMillis();
        /// Turn-only: what the session still held for the peer last time.
        int lastPending;

        H2Pipe(int streamId, Request request, Response response, int fd, H2Wake wake,
                java.util.concurrent.atomic.AtomicInteger inFlight) {
            this.streamId = streamId;
            this.request = request;
            this.response = response;
            this.fd = fd;
            this.wake = wake;
            this.inFlight = inFlight;
        }

        /// Wakes the turn, unless it has detached this pipe and may be closing
        /// the wake target. Held only for the signal itself, never across a wait.
        void signalTurn() {
            synchronized (lock) {
                if (wake != null) {
                    wake.signal();
                }
            }
        }

        /// The turn gives up on this pipe: no further signal reaches it. Answers
        /// whether the writer has settled, in which case the caller releases.
        boolean detach() {
            synchronized (lock) {
                wake = null;
                return state.get() == 3;
            }
        }

        boolean detached() {
            synchronized (lock) {
                return wake == null;
            }
        }

        /// Releases the request and its in-flight count, once, from either side.
        void releaseOnce() {
            if (released.compareAndSet(false, true)) {
                request.release();
                inFlight.decrementAndGet();
            }
        }

        @Override
        public void run() {
            if (!state.compareAndSet(0, 1)) {
                return;
            }
            // Still this request's code, so a stop() it calls is discounted as
            // one from the handler is.
            SERVING_FD.set(Integer.valueOf(fd));
            SERVING_H2.set(Boolean.TRUE);
            try {
                // A Response is one request's: the server fills in its headers,
                // file and spool as it sends it, and HTTP/1 clears the writer
                // the same way once written. A handler returning one shared
                // instance to many requests is not supported on any path.
                BodyWriter writer = response.bodyWriter;
                response.bodyWriter = null;
                writer.writeTo(this);
                push(true);
                outcome.set(1);
            } catch (StreamCancelledException cancelled) {
                outcome.set(2);
            } catch (IOException | RuntimeException failed) {
                handlerFailed(failed);
                outcome.set(2);
            } finally {
                // An Error leaves the outcome unset: the stream is reset.
                outcome.compareAndSet(0, 2);
                SERVING_FD.set(null);
                SERVING_H2.set(null);
                boolean orphaned;
                // Settled BEFORE the signal: a turn woken by it must see the
                // writer done, or it ends nothing and sleeps with no wake coming.
                synchronized (lock) {
                    state.set(3);
                    orphaned = wake == null;
                    if (!orphaned) {
                        wake.signal();
                    }
                }
                if (orphaned) {
                    releaseOnce();
                }
            }
        }

        @Override
        public void write(int value) throws IOException {
            if (count == buffer.length) {
                push(false);
            }
            buffer[count++] = (byte) value;
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            if (offset < 0 || length < 0 || offset > data.length - length) {
                throw new IndexOutOfBoundsException();
            }
            while (length > 0) {
                if (count == buffer.length) {
                    push(false);
                }
                int n = Math.min(length, buffer.length - count);
                System.arraycopy(data, offset, buffer, count, n);
                count += n;
                offset += n;
                length -= n;
            }
        }

        /// An explicit flush is a request to send now (an SSE event), so the
        /// turn is woken for it.
        @Override
        public void flush() throws IOException {
            push(true);
        }

        /// BodyWriter's promise: closing the output flushes it.
        @Override
        public void close() throws IOException {
            push(true);
        }

        private void push(boolean wakeTurn) throws IOException {
            if (cancelled.get()) {
                throw new StreamCancelledException();
            }
            boolean wasEmpty = false;
            if (count > 0) {
                byte[] chunk = new byte[count];
                System.arraycopy(buffer, 0, chunk, 0, count);
                count = 0;
                synchronized (chunks) {
                    wasEmpty = chunks.isEmpty();
                    chunks.add(chunk);
                    queued += chunk.length;
                }
            }
            if (wakeTurn || wasEmpty) {
                signalTurn();
            }
            long nap = 1;
            while (queuedBytes() > HTTP2_PIPE_BYTES) {
                if (cancelled.get()) {
                    throw new StreamCancelledException();
                }
                if (VirtualThread.current() != 0) {
                    napUntil(System.currentTimeMillis() + nap);
                } else {
                    try {
                        Thread.sleep(nap);
                    } catch (InterruptedException err) {
                        Thread.currentThread().interrupt();
                        java.io.InterruptedIOException stop = new java.io.InterruptedIOException("streamed body interrupted");
                        stop.initCause(err);
                        throw stop;
                    }
                }
                nap = Math.min(16, nap * 2);
            }
        }

        int queuedBytes() {
            synchronized (chunks) {
                return queued;
            }
        }

        byte[] poll() {
            synchronized (chunks) {
                if (chunks.isEmpty()) {
                    return null;
                }
                byte[] chunk = (byte[]) chunks.removeFirst();
                queued -= chunk.length;
                return chunk;
            }
        }

        boolean settled() {
            return state.get() == 3;
        }
    }

    /// Streamed-body writer threads alive in this process (pool mode). The
    /// per-connection window bounds one connection's share, not the sum over
    /// connections, and a thread the platform cannot create is not an exception
    /// on ParparVM -- the runtime exits. Past the cap a stream is reset, as one
    /// nothing can take is while shutting down, and the client may retry it.
    private static final java.util.concurrent.atomic.AtomicInteger H2_BODY_WRITERS =
            new java.util.concurrent.atomic.AtomicInteger();
    /// The cap on [#H2_BODY_WRITERS]: `cn1.http2.body.writers` in the
    /// application's configuration, or the CN1_HTTP2_BODY_WRITERS variable it
    /// maps to, 256 unless set. Process-wide like the count it bounds, so the
    /// last Backend to start sets it. Written before a server starts, which
    /// publishes it to the turns, like the stream parallelism setting.
    private static int maxH2BodyWriters = envInt("CN1_HTTP2_BODY_WRITERS", 256);

    /// Sets [#maxH2BodyWriters]; a value below one (not configured) restores
    /// the default. Called before a server starts.
    static void configureHttp2BodyWriters(int writers) {
        maxH2BodyWriters = writers >= 1 ? writers : envInt("CN1_HTTP2_BODY_WRITERS", 256);
    }

    /// Runs one streamed body on a thread of its own and frees its slot under
    /// [#maxH2BodyWriters] when it ends, however it ends.
    private static final class H2BodyWriter implements Runnable {
        private final Runnable pipe;

        H2BodyWriter(Runnable pipe) {
            this.pipe = pipe;
        }

        @Override
        public void run() {
            try {
                pipe.run();
            } finally {
                H2_BODY_WRITERS.decrementAndGet();
            }
        }
    }

    /// Starts a streamed body's writer. Never run on the turn: the writer waits
    /// for the turn to drain it, so running it here would wait on itself. Where
    /// nothing takes it (shutting down) the stream is reset instead.
    private void dispatchHttp2Pipe(H2Pipe pipe) {
        boolean started;
        if (virtualThreads) {
            started = submitVirtualTask(pipe, this);
        } else if (!running || workers.isShutdown()) {
            started = false;           // stopping: reset below, as before
        } else {
            // Pool mode: a thread of its own, never a pool worker. The turn
            // already holds one worker while it drains the body, and a writer
            // idle between events -- an event stream, for the life of a page --
            // would hold a second: two idle streams then starve a pool of four,
            // and a pool of one could never start the writer at all. Bounded by
            // the stream window per connection, like the turn itself.
            if (H2_BODY_WRITERS.incrementAndGet() > maxH2BodyWriters) {
                H2_BODY_WRITERS.decrementAndGet();
                started = false;
            } else {
                Thread own = new Thread(new H2BodyWriter(pipe), "cn1-h2-body");
                own.setDaemon(true);
                boolean launched = false;
                try {
                    own.start();
                    launched = true;
                } finally {
                    if (!launched) {
                        // Never ran, so its finally never will: give the slot back
                        // here or the cap shrinks by one for good (JavaSE throws on a
                        // thread it cannot create; ParparVM exits instead).
                        H2_BODY_WRITERS.decrementAndGet();
                    }
                }
                started = true;
            }
        }
        if (!started && pipe.state.compareAndSet(0, 3)) {
            // Settled with a failed outcome, NOT cancelled: `cancelled` means the
            // stream is already gone, and drainHttp2Pipes sends nothing for one.
            // Left uncancelled, the drain resets it -- otherwise the client had
            // the headers and then waited on a stream nobody would ever end.
            pipe.outcome.set(2);
            pipe.response.releaseWriter();
        }
    }

    /// Feeds what the streamed bodies' writers queued into the session, ends or
    /// resets the streams whose writers are done, and releases the pipes that
    /// have settled, flushing as it goes. Turn only. The session takes a streamed
    /// body one chunk at a time -- the next only once the last has drained -- so
    /// a chunk is fed, flushed, and the next fed while the peer's window lasts.
    private void drainHttp2Pipes(List pipes, Http2 h2, int fd, long session) throws IOException {
        long now = System.currentTimeMillis();
        for (int each = pipes.size() - 1 ; each >= 0 ; each--) {
            H2Pipe pipe = (H2Pipe) pipes.get(each); //NOPMD CloseResource - the writer's own output; the turn ends it with END_STREAM or a reset
            if (pipe.state.get() == 0 && now - pipe.dispatchedAt > SOCKET_TIMEOUT_MILLIS
                    && pipe.state.compareAndSet(0, 3)) {
                // Pool mode, every worker busy (long event streams on other
                // connections) for a whole socket timeout: the writer cannot run
                // on the turn -- it waits for the turn to drain it -- so the
                // stream is reset rather than left open with only its headers.
                pipe.response.releaseWriter();
                pipe.outcome.set(2);
                if (!pipe.cancelled.getAndSet(true)) {
                    h2.resetStream(pipe.streamId);
                    flushHttp2Turn(fd, session, h2);
                }
            }
            if (!pipe.cancelled.get() && !pipe.endSent) {
                int pending = h2.streamPending(pipe.streamId);
                if (pending < 0) {
                    // The peer reset or closed the stream.
                    pipe.cancelled.set(true);
                } else {
                    if (pending < pipe.lastPending) {
                        pipe.lastProgress = now;    // the peer took some
                    }
                    byte[] chunk;
                    while (pending == 0 && (chunk = pipe.poll()) != null) {
                        h2.streamChunk(pipe.streamId, chunk, chunk.length, false);
                        flushHttp2Turn(fd, session, h2);
                        pipe.lastProgress = now;
                        pending = h2.streamPending(pipe.streamId);
                        if (pending < 0) {
                            pipe.cancelled.set(true);
                        }
                    }
                    if (pipe.cancelled.get()) { // NOPMD EmptyControlStatement: the peer closed it above
                        // nothing more to send
                    } else if (pipe.settled() && pending == 0 && pipe.queuedBytes() == 0) {
                        if (pipe.outcome.get() == 1) {
                            h2.streamChunk(pipe.streamId, new byte[0], 0, true);
                            pipe.endSent = true;
                        } else {
                            h2.resetStream(pipe.streamId);
                            pipe.cancelled.set(true);
                        }
                        flushHttp2Turn(fd, session, h2);
                    } else if (pending > 0 && now - pipe.lastProgress > SOCKET_TIMEOUT_MILLIS) {
                        // A peer that has granted no window for a socket timeout:
                        // the same deadline a stalled HTTP/1 download gets.
                        h2.resetStream(pipe.streamId);
                        pipe.cancelled.set(true);
                        flushHttp2Turn(fd, session, h2);
                    } else if (pending == 0 && pipe.state.get() != 0) {
                        pipe.lastProgress = now;
                    }
                    pipe.lastPending = pending;
                }
            }
            if (pipe.cancelled.get() && pipe.state.compareAndSet(0, 3)) {
                // Reset before its writer started: it never will, so it does
                // not run against a stream the turn already knows is gone.
                pipe.response.releaseWriter();
                pipe.outcome.set(2);
            }
            if (pipe.settled() && (pipe.endSent || pipe.cancelled.get())) {
                pipes.remove(each);
                pipe.releaseOnce();
            } else if (pipe.cancelled.get()) {
                // Reset while its writer is parked between events: free the
                // stream's slot now. Detached, the writer releases its request
                // when it returns, as at connection teardown.
                pipes.remove(each);
                if (pipe.detach()) {
                    pipe.releaseOnce();
                }
            }
        }
    }

    /// The connection is ending: cancels every streamed body, waits for its
    /// writer to stop, and releases its request.
    private void releaseHttp2Pipes(List pipes) {
        for (Object element : pipes) {
            H2Pipe pipe = (H2Pipe) element; //NOPMD CloseResource - cancelled, not closed: its writer may still be inside write()
            pipe.cancelled.set(true);
            if (pipe.state.compareAndSet(0, 3)) {
                pipe.response.releaseWriter();
            }
            // Never wait for the writer: one parked in its own code between
            // events would hold this turn, its fd and its session for as long as
            // it liked. Detached, it releases the request itself when it ends.
            if (pipe.detach()) {
                pipe.releaseOnce();
            }
        }
        pipes.clear();
    }

    /// Starts an exchange's handler on the pool, or on a virtual task. Where
    /// neither takes it (shutting down) it stays unclaimed and the turn runs it.
    private void dispatchHttp2Exchange(H2Exchange exchange) {
        if (virtualThreads) {
            if (!submitVirtualTask(exchange, this)) {
                exchange.run();
            }
            return;
        }
        try {
            workers.execute(exchange);
        } catch (java.util.concurrent.RejectedExecutionException stopping) {
            exchange.run();
        }
    }

    /// Removes and returns the first exchange in `window` whose handler has
    /// finished, or null when none has.
    private static H2Exchange takeFinishedHttp2Exchange(List window) {
        for (int each = 0 ; each < window.size() ; each++) {
            H2Exchange exchange = (H2Exchange) window.get(each);
            if (exchange.finished()) {
                window.remove(each);
                return exchange;
            }
        }
        return null;
    }

    /// How long an exchange may wait for a pool worker before the turn runs it.
    private static final long HTTP2_UNCLAIMED_MILLIS = 20;

    /// Runs, on the turn, an exchange no worker has started for a while -- the
    /// pool is busy -- and answers whether there was one. So a saturated pool
    /// degrades to the old serial order rather than a turn waiting on a queue it
    /// is part of. Pool mode only: a virtual task always gets a virtual thread,
    /// and taking one that merely has not been scheduled YET put a slow handler
    /// on the turn, holding every finished response behind it.
    private static boolean runUnclaimedHttp2Exchange(List window) {
        long now = System.currentTimeMillis();
        for (Object element : window) {
            H2Exchange exchange = (H2Exchange) element;
            if (exchange.state.get() == 0
                    && now - exchange.dispatchedAt >= HTTP2_UNCLAIMED_MILLIS) {
                exchange.run();
                return true;
            }
        }
        return false;
    }

    /// How an HTTP/2 turn is woken when one of its handlers finishes, so it
    /// submits the response at once rather than at its next poll.
    ///
    /// On a virtual thread the turn naps, and a finishing handler cuts the nap
    /// short through its host (nudgeVirtualThread). Frames from the peer do not
    /// end a nap, so the nap stays short while the peer is sending and backs off
    /// while it is quiet. On a pool worker the turn waits on a poller holding the
    /// connection and a wake pipe, created the first time it has to wait: a
    /// frame or a finished handler ends that wait, with no polling at all.
    private static final class H2Wake {
        /// The host and handle of the turn's virtual thread, or null and 0.
        final VtHost host;
        final long handle;
        /// The pipe's write end once it exists, else -1. Read by the handlers'
        /// threads; written before the turn last checks for finished exchanges.
        final java.util.concurrent.atomic.AtomicInteger writeFd =
                new java.util.concurrent.atomic.AtomicInteger(-1);
        /// Exchanges that may still signal; the pipe is closed only at zero.
        final java.util.concurrent.atomic.AtomicInteger outstanding =
                new java.util.concurrent.atomic.AtomicInteger();
        // Touched by the turn only.
        int readFd = -1;
        Reactor poller;
        boolean pollerFailed;
        long napMillis = 1;

        H2Wake(VtHost host, long handle) {
            this.host = host;
            this.handle = handle;
        }

        void signal() {
            if (host != null) {
                nudgeVirtualThread(host, handle);
                return;
            }
            int write = writeFd.get();
            if (write >= 0) {
                Reactor.wake(write);
            }
        }
    }

    /// The turn's wake target: its virtual thread's host where it runs on one.
    private H2Wake newHttp2Wake(int fd) {
        long self = virtualThreads ? VirtualThread.current() : 0;
        if (self != 0 && vtHosts != null) {
            return new H2Wake(ownerOf(fd), self);
        }
        return new H2Wake(null, 0);
    }

    /// Waits for a handler to finish or for the peer to send, at most `limit`
    /// milliseconds. `quiet` says the last wait brought nothing from the peer.
    private void awaitHttp2Progress(int fd, boolean peerGone, H2Wake wake, long limit,
                                    boolean quiet) {
        if (virtualThreads && VirtualThread.current() != 0) {
            // A nap frees the host for every other connection on it. Short while
            // the peer is active, so new streams and WINDOW_UPDATEs are taken
            // promptly; backing off to 16ms while it is quiet, so a connection
            // waiting on one slow handler costs some sixty wakeups a second, not a
            // thousand. A finished handler ends the nap whatever its length.
            wake.napMillis = quiet ? Math.min(16, wake.napMillis * 2) : 1;
            napUntil(System.currentTimeMillis() + Math.min(limit, wake.napMillis));
            return;
        }
        if (wake.poller == null && !wake.pollerFailed) {
            int[] pipe = Reactor.createWakePipe();
            if (pipe != null) {
                Reactor made = null;
                try {
                    made = Reactor.create();
                    made.add(pipe[0], Reactor.READ);
                    wake.poller = made;
                    wake.readFd = pipe[0];
                    wake.writeFd.set(pipe[1]);
                    // Back to the caller, which checks for finished exchanges
                    // again: one that finished before writeFd was set wrote no
                    // byte, and waiting now would miss it.
                    return;
                } catch (IOException failed) {
                    if (made != null) {
                        made.close();
                    }
                    ServerSocket.closeFd(pipe[0]);
                    ServerSocket.closeFd(pipe[1]);
                }
            }
            wake.pollerFailed = true;
        }
        if (wake.poller == null) {
            // No poller to be had: poll the socket briefly, as a last resort.
            try {
                if (peerGone) {
                    Thread.sleep(2);
                } else {
                    ServerSocket.awaitReadable(fd, 2);
                }
            } catch (IOException failed) {
                // The read that follows sees the same failure and says so.
            } catch (InterruptedException err) {
                Thread.currentThread().interrupt();
            }
            return;
        }
        // The connection is on the poller only for the length of this wait. Left
        // there, it would still be registered when the turn hands it back to the
        // reactor and the next turn begins -- and the JavaSE arm's selector makes
        // a registered channel non-blocking, which a plaintext pool turn's writes
        // and a gRPC call's reads must not see. A socket at EOF is not added at
        // all: it reports readable on every wait, so only handlers are waited for.
        boolean watchPeer = !peerGone;
        if (watchPeer) {
            try {
                wake.poller.add(fd, Reactor.READ);
            } catch (IOException failed) {
                watchPeer = false;
            }
        }
        int[] ready = new int[2];
        int n;
        try {
            n = wake.poller.await(ready, (int) Math.max(1, Math.min(limit, 1000)));
        } catch (IOException failed) {
            n = 0;
        }
        if (watchPeer) {
            wake.poller.remove(fd);
            if (sessionOf(fd) == 0) {
                // Back to the mode a plaintext pool turn runs in (see serve); a
                // no-op on the translated arms, whose pollers never change it.
                try {
                    ServerSocket.setBlocking(fd, true);
                } catch (IOException failed) {
                    // The next read or write sees the same failure and says so.
                }
            }
        }
        for (int each = 0 ; each < n ; each++) {
            if (ready[each] == wake.readFd) {
                Reactor.drainWake(wake.readFd);
            }
        }
    }

    /// Closes the turn's wake pipe and poller, once no handler can still write
    /// to the pipe.
    private void closeHttp2Wake(H2Wake wake) {
        if (wake == null) {
            return;
        }
        while (wake.outstanding.get() > 0) {
            if (virtualThreads && VirtualThread.current() != 0) {
                napUntil(System.currentTimeMillis() + 1);
            } else {
                try {
                    Thread.sleep(1);
                } catch (InterruptedException err) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        if (wake.poller != null) {
            wake.poller.close();
            wake.poller = null;
        }
        int write = wake.writeFd.getAndSet(-1);
        if (write >= 0) {
            ServerSocket.closeFd(write);
        }
        if (wake.readFd >= 0) {
            ServerSocket.closeFd(wake.readFd);
            wake.readFd = -1;
        }
    }

    /// How long the turn may wait before running an unclaimed exchange itself.
    private static long untilUnclaimedDue(List window) {
        long now = System.currentTimeMillis();
        long due = 1000;
        for (Object element : window) {
            H2Exchange exchange = (H2Exchange) element;
            if (exchange.state.get() == 0) {
                due = Math.min(due, Math.max(1, HTTP2_UNCLAIMED_MILLIS - (now - exchange.dispatchedAt)));
            }
        }
        return due;
    }

    /// When over budget: refuses the streams whose handlers have not started, so
    /// the peer may send them again, and releases them. The running ones finish.
    private void refuseUnclaimedHttp2Exchanges(List window, Http2 h2) {
        for (int each = window.size() - 1 ; each >= 0 ; each--) {
            H2Exchange exchange = (H2Exchange) window.get(each);
            if (!exchange.cancel()) {
                continue;
            }
            window.remove(each);
            exchange.wake.outstanding.decrementAndGet();
            try {
                h2.refuseStream(exchange.stream.getId());
            } catch (IOException ignored) {
                // The stream is already gone; nothing is owed to it.
            }
            exchange.request.release();
            inFlightRequests.decrementAndGet();
            // Answered, as the 400s and 413s are, if by a reset.
            requestsServed.incrementAndGet();
        }
    }

    /// Feeds the session whatever the peer has already sent, without waiting:
    /// new streams, RST_STREAM and WINDOW_UPDATE are taken while handlers run.
    /// Answers -1 when the peer has gone, 1 when anything was received, else 0.
    private static int pumpHttp2(int fd, long session, Http2 h2) throws IOException {
        byte[] scratch = null;
        int received = 0;
        while (true) {
            boolean ready = ServerSocket.awaitReadable(fd, 0)
                    || session != 0 && Tls.pending(session) > 0;
            if (!ready) {
                return received;
            }
            if (scratch == null) {
                scratch = new byte[16384];
            }
            int n = session != 0 ? Tls.readNow(session, scratch, 0, scratch.length)
                    : readFrom(fd, session, scratch, 0, scratch.length);
            if (n == Tls.WOULD_BLOCK) {
                return received;        // a partial TLS record; the rest comes later
            }
            if (n <= 0) {
                return -1;
            }
            h2.receive(scratch, 0, n);
            received = 1;
        }
    }

    /// At the end of a turn, normally a no-op: whatever is still in the window
    /// -- the turn failed -- is waited for and released, so the in-flight count,
    /// the request's body and its span are not leaked with it. Its handler does
    /// not touch the session, so it may outlive a dropped connection.
    private void releaseHttp2Window(List window) {
        for (Object element : window) {
            H2Exchange exchange = (H2Exchange) element;
            // Never started: cancelled, not run. The connection has failed, and
            // running a handler -- a POST, say -- whose answer can no longer be
            // sent would only do its side effects for nobody.
            if (exchange.cancel()) {
                exchange.wake.outstanding.decrementAndGet();
            }
            while (!exchange.settled()) {
                if (virtualThreads && VirtualThread.current() != 0) {
                    napUntil(System.currentTimeMillis() + 1);
                } else {
                    try {
                        Thread.sleep(1);
                    } catch (InterruptedException err) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
            // Still in the window, so never submitted: its file or Closeable
            // writer would otherwise stay open.
            if (exchange.response != null) {
                exchange.response.discard();
            }
            exchange.request.release();
            inFlightRequests.decrementAndGet();
            Tracing.endServer(exchange.span, -1, exchange.escaped != null
                    ? exchange.escaped : exchange.handlerError);
        }
        window.clear();
    }

    /// One turn of an HTTP/2 connection: read what is available, answer every
    /// request that completed, flush, and hand the descriptor back to the reactor.
    ///
    /// Deliberately the same shape as the HTTP/1.1 path rather than a worker that
    /// owns the connection for its lifetime. h2 connections are long-lived by
    /// design, so pinning a worker to each would mean the pool size is the limit on
    /// concurrent clients -- the exact thing the reactor exists to avoid.
    private void serveHttp2(int fd, long session, byte[] pending, int pendingLength) {
        Http2 h2;
        // Held for the WHOLE turn, not just while a handler runs. The per-stream
        // count below drops to zero as the last response is submitted, and the
        // flush and the liveness check after the loop still call into nghttp2 and
        // the TLS session -- so stop() could see nothing in flight and free both
        // underneath this thread. A turn with no completed request at all, one
        // that only pumped control frames, was never counted by anything.
        http2Turns.incrementAndGet();
        // The streams whose handlers are running or awaiting submission.
        List window = new ArrayList();
        // Streamed bodies being written off the turn; see H2Pipe.
        List pipes = new ArrayList();
        long stalledSince = 0;
        long stalledMark = 0;
        H2Wake wake = null;
        try {
            Object existing = http2Sessions.get(Integer.valueOf(fd));
            if (existing == null) {
                // Told to the native side once, where the reservation happens.
                // Idempotent, so doing it per session rather than finding a
                // startup hook costs an atomic store on a path that is already
                // creating a session.
                Http2.setMaxBodyBytes(MAX_OPEN_H2_BODY_BYTES);
                Http2.setBodyLimits(MAX_SPOOLED_BODY_BYTES, SPOOL_THRESHOLD, SPOOL_DIRECTORY);
                Http2.setMaxFileBodies(MAX_OPEN_H2_FILES);
                h2 = Http2.create();
                http2Sessions.put(Integer.valueOf(fd), h2);
                // The SETTINGS preface has to reach the client before anything else.
                flushHttp2Turn(fd, session, h2);
            } else {
                h2 = (Http2) existing;
            }

            if (pending != null && pendingLength > 0) {
                // Bytes already read while deciding this was h2, preface included.
                h2.receive(pending, 0, pendingLength);
            } else {
                byte[] scratch = new byte[16384];
                // Pool mode never waits on the peer for the rest of a TLS record:
                // nothing decryptable yet means an empty turn and a re-arm below.
                // A pool-mode turn may be a write-readiness wake with nothing to
                // read (pending output), so it never blocks on the read either.
                int n;
                if (virtualThreads) {
                    n = readFrom(fd, session, scratch, 0, scratch.length);
                } else if (session != 0) {
                    n = Tls.readNow(session, scratch, 0, scratch.length);
                } else {
                    n = ServerSocket.awaitReadable(fd, 0)
                            ? readFrom(fd, session, scratch, 0, scratch.length) : Tls.WOULD_BLOCK;
                }
                if (n == Tls.WOULD_BLOCK && !virtualThreads) {
                    n = 0;
                } else if (n <= 0) {
                    drop(fd);
                    return;
                }
                if (n > 0) {
                    h2.receive(scratch, 0, n);
                }
                // Decrypted bytes OpenSSL still holds are invisible to the
                // reactor; take them now or they wait for the client's next send.
                while (n > 0 && session != 0 && Tls.pending(session) > 0) {
                    n = Tls.read(session, scratch, 0, scratch.length);
                    if (n > 0) {
                        h2.receive(scratch, 0, n);
                    }
                }
            }

            // Every submitted body is COPIED into a native buffer that lives until
            // the flush after this loop, so a connection completing many streams at
            // once holds all of them at the same time: with the concurrency this
            // server advertises and an endpoint returning a large body, one client
            // could hold hundreds of megabytes of native response buffers on top of
            // the Java ones. Draining when enough has piled up bounds that without
            // paying a syscall per response.
            long queuedBodyBytes = 0;
            Http2.Stream stream;
            // Handlers run CONCURRENTLY (issue 6456). Each stream that passes the
            // checks below becomes an H2Exchange whose handler runs on the pool or
            // on a virtual task, while this turn keeps every call into nghttp2 and
            // the TLS session to itself: it submits each response as its handler
            // finishes, takes new streams as the window frees up, and reads the
            // socket meanwhile so streams that arrive while a slow handler runs are
            // not held behind it. Serving them one after the other made
            // multiplexing pointless -- thirty streams on one connection each
            // waited for every handler ahead of it, which is what a proxy that
            // multiplexes to the origin (Cloudflare) turned into a latency tail of
            // seconds. The window is bounded; see http2StreamParallelism.
            int parallelism = http2StreamParallelism();
            boolean overBudget = false;
            boolean peerGone = false;
            boolean quiet = false;
            // A gRPC call taken while handlers were running: served once they
            // have all been answered (see below), never ahead of them.
            Http2.Stream pendingGrpc = null;
            Map pendingGrpcHeaders = null;
            while (true) {
                // Parallelism bounds how many of this connection's handlers RUN
                // at once, not how many streams it accepts: a stream past it waits
                // in the session, as a pipelined HTTP/1.1 request waits on its
                // connection, and is taken when a slot frees. Refusing it instead
                // would turn a concurrency setting into a client-visible error;
                // the session's own stream limit is what the peer is told.
                //
                // Over budget is re-judged on the LIVE figures every round, not
                // latched: the turn outlives it while an event stream stays open,
                // and a WINDOW_UPDATE that drains the large reply would otherwise
                // leave every later request waiting on a pipe that may idle for
                // hours. Only the admission is resumed; the parallelism and the
                // session's stream limit still bound what is taken.
                if (overBudget && h2.pendingBodyBytes() <= MAX_QUEUED_H2_BODY_BYTES
                        && Http2.pendingBodyFiles() <= MAX_OPEN_H2_FILES
                        && Http2.pendingBodyBytesAll() <= MAX_OPEN_H2_BODY_BYTES) {
                    overBudget = false;
                }
                while (!overBudget && !peerGone && pendingGrpc == null
                        && window.size() + pipes.size() < parallelism
                        && (stream = h2.nextRequest()) != null) {
                    // :authority is what Host is in HTTP/1.1, so the handler sees a
                    // request shaped exactly like an HTTP/1.1 one. Which means it has
                    // to be held to the same rules: a handler reading getHeader("host")
                    // cannot tell which protocol carried the request, so an authority
                    // refused on one side and served on the other is one server giving
                    // two answers. RFC 9113 8.3.1 also requires :authority and a Host
                    // field to agree when both are sent.
                    Map headers = new LinkedHashMap(stream.getHeaders());
                    Object carriedHost = headers.get("host");
                    String authority = stream.getAuthority();
                    if (authority != null) {
                        if (carriedHost != null
                                && !String.valueOf(carriedHost).equalsIgnoreCase(authority)) {
                            if (!h2.respond(stream.getId(), 400, "text/plain", new ArrayList(),
                                    asciiBytes("the authority and the Host header disagree"))) {
                                h2.respond(stream.getId(), 400, "text/plain",
                                           new ArrayList(), null);
                            }
                            requestsServed.incrementAndGet();
                            continue;
                        }
                        headers.put("host", authority);
                    }
                    Object effectiveHost = headers.get("host");
                    // AT LEAST ONE OF THEM, which is what the HTTP/1.1 parser requires
                    // of Host. A stream carrying neither :authority nor Host used to
                    // skip this check entirely and reach the handler with no authority
                    // at all, so anything routing or authorising on the host saw a null
                    // over h2 and a 400 over h1 for the same request. RFC 9113 calls
                    // that stream malformed.
                    if (effectiveHost == null) {
                        if (!h2.respond(stream.getId(), 400, "text/plain", new ArrayList(),
                                asciiBytes("the request carries neither :authority nor Host"))) {
                            h2.respond(stream.getId(), 400, "text/plain", new ArrayList(), null);
                        }
                        requestsServed.incrementAndGet();
                        continue;
                    }
                    if (!isAuthority(String.valueOf(effectiveHost))) {
                        if (!h2.respond(stream.getId(), 400, "text/plain", new ArrayList(),
                                asciiBytes("the authority is not a valid authority"))) {
                            h2.respond(stream.getId(), 400, "text/plain", new ArrayList(), null);
                        }
                        requestsServed.incrementAndGet();
                        continue;
                    }
                    if (stream.isStreaming()) {
                        // A gRPC call: its request messages arrive while it runs, so
                        // it is served here, on this connection's turn, before any of
                        // the body handling below, which waits for a whole body. It
                        // holds the turn for as long as it streams, so the handlers
                        // already running are answered first rather than left
                        // finished and unsent behind it.
                        if (!window.isEmpty()) {
                            pendingGrpc = stream;
                            pendingGrpcHeaders = headers;
                            break;
                        }
                        serveGrpc(fd, session, h2, stream, headers);
                        requestsServed.incrementAndGet();
                        continue;
                    }
                    byte[] h2RequestBody = stream.getBody();
                    // A body past the spool threshold arrived in a file (the native
                    // receiver spools under the same limits as HTTP/1). Binary and
                    // unencoded, it stays there for getBodyStream, exactly as HTTP/1
                    // keeps it; otherwise it is text or compressed, which HTTP/1 holds
                    // in memory under MAX_BODY_BYTES, so it is read back under that
                    // same rule and decoded the ordinary way below.
                    Spool h2Spool = null;
                    int h2BodyFd = stream.takeBodyFd();
                    if (h2BodyFd >= 0) {
                        h2Spool = Spool.adopt(h2BodyFd, stream.getBodyLength());
                        Object h2Type = headers.get("content-type");
                        Object h2Coding = headers.get("content-encoding");
                        if (!isSpoolable(h2Type == null ? null : h2Type.toString(),
                                h2Coding == null ? null : h2Coding.toString())) {
                            byte[] loaded = null;
                            if (h2Spool.length() <= MAX_BODY_BYTES) {
                                try {
                                    loaded = h2Spool.toBytes();
                                } catch (IOException unreadable) {
                                    loaded = null;
                                }
                            }
                            h2Spool.close();
                            h2Spool = null;
                            if (loaded == null) {
                                if (!h2.respond(stream.getId(), 413, "text/plain", new ArrayList(),
                                        asciiBytes("request body too large"))) {
                                    h2.respond(stream.getId(), 413, "text/plain", new ArrayList(), null);
                                }
                                requestsServed.incrementAndGet();
                                continue;
                            }
                            h2RequestBody = loaded;
                        }
                    }
                    // The route's @RequestBodyLimit. The native receiver has already
                    // taken the body under the server's own limits -- so memory is
                    // bounded by those, not by the route's -- and this refuses what
                    // the route would not accept, as HTTP/1 refuses it before reading.
                    long h2Length = h2Spool != null ? h2Spool.length()
                            : h2RequestBody == null ? 0 : h2RequestBody.length;
                    if (h2Length > 0 && handler instanceof BodyLimits) {
                        long routeLimit = ((BodyLimits) handler).bodyLimit(new Request(
                                stream.getMethod(), stream.getPath(), "HTTP/2", headers, null));
                        if (routeLimit >= 0 && h2Length > routeLimit) {
                            if (h2Spool != null) {
                                h2Spool.close();
                            }
                            if (!h2.respond(stream.getId(), 413, "text/plain", new ArrayList(),
                                    asciiBytes("request body too large"))) {
                                h2.respond(stream.getId(), 413, "text/plain", new ArrayList(), null);
                            }
                            requestsServed.incrementAndGet();
                            continue;
                        }
                    }
                    // The body read through the same decision HTTP/1 makes -- gzip,
                    // then text or bytes by Content-Type -- so a handler cannot tell
                    // which protocol carried it. Decided here rather than in
                    // getBodyAsString, because this is where a status code can be
                    // produced: the decoder has no way to answer 400, and returning
                    // null there would have made a malformed body indistinguishable
                    // from an absent one.
                    String h2Text = null;
                    byte[] h2Binary = null;
                    if (h2RequestBody != null && h2RequestBody.length > 0) {
                        Object[] content;
                        try {
                            content = bodyContent(new Request(stream.getMethod(), stream.getPath(),
                                    "HTTP/2", headers, null), h2RequestBody, 0, h2RequestBody.length);
                        } catch (ProtocolException refused) {
                            if (!h2.respond(stream.getId(), refused.status, "text/plain",
                                    new ArrayList(), asciiBytes(refused.getMessage()))) {
                                // The explanation is itself a body, and under a full
                                // process budget respond() takes nothing and says so.
                                // Ignoring that left the stream unanswered until the
                                // connection timed out -- a client that sent bad bytes
                                // under load simply hung. The status still has to
                                // arrive; only the sentence is optional.
                                h2.respond(stream.getId(), refused.status, "text/plain",
                                        new ArrayList(), null);
                            }
                            requestsServed.incrementAndGet();
                            continue;
                        }
                        h2Text = (String) content[0];
                        h2Binary = (byte[]) content[1];
                    }
                    if (!targetDecodesToUtf8(stream.getPath())) {
                        // The same rule the HTTP/1 request line takes, because the
                        // handler cannot tell which protocol carried it. Fixing this in
                        // the parser alone left "?name=%C3%28" refused over HTTP/1 and
                        // served over h2 -- one server, two answers, which is the shape
                        // of defect this whole file keeps closing. The control-byte
                        // rule rides in the same call on both, which is why this says
                        // what the HTTP/1 side says.
                        if (!h2.respond(stream.getId(), 400, "text/plain", new ArrayList(),
                                asciiBytes("the request target holds a control character "
                                        + "or is not valid UTF-8"))) {
                            h2.respond(stream.getId(), 400, "text/plain", new ArrayList(), null);
                        }
                        requestsServed.incrementAndGet();
                        if (h2Spool != null) {
                            h2Spool.close();
                        }
                        continue;
                    }
                    if (targetHasFragment(stream.getPath())) {
                        // The same rule the HTTP/1 request line takes, beside it for
                        // the same reason the UTF-8 one is: the handler cannot tell
                        // which protocol carried the request, so a target refused on
                        // one and served on the other is one server with two answers.
                        if (!h2.respond(stream.getId(), 400, "text/plain", new ArrayList(),
                                asciiBytes("the request target carries a fragment"))) {
                            h2.respond(stream.getId(), 400, "text/plain", new ArrayList(), null);
                        }
                        requestsServed.incrementAndGet();
                        if (h2Spool != null) {
                            h2Spool.close();
                        }
                        continue;
                    }
                    if (!isKnownMethod(stream.getMethod())) {
                        // 501 before the handler, for the same reason the HTTP/1
                        // request line answers 501: the path may well exist, the verb
                        // is what is unknown. Without this the two protocols
                        // DISAGREED on the same server -- "BREW", or a lowercase
                        // "get", was refused over HTTP/1 and handed to application
                        // code over h2, where a generated router turns it into a 404
                        // and a hand-written handler may treat anything that is not a
                        // GET as a write.
                        if (!h2.respond(stream.getId(), 501, "text/plain", new ArrayList(),
                                asciiBytes("unsupported method"))) {
                            h2.respond(stream.getId(), 501, "text/plain", new ArrayList(), null);
                        }
                        requestsServed.incrementAndGet();
                        if (h2Spool != null) {
                            h2Spool.close();
                        }
                        continue;
                    }
                    Request request = new Request(stream.getMethod(), stream.getPath(),
                            "HTTP/2", headers, h2Text, h2Binary);
                    if (h2Spool != null) {
                        request.setBody(h2Spool);
                    }
                    request.peerFd = fd;
                    // Resolved HERE, on the turn, not lazily on the handler's
                    // thread: if the turn fails it drops the descriptor while
                    // handlers still run, and the number can then belong to
                    // another client's connection.
                    request.peer();
                    request.overTls = tls != null;
                    request.tlsSession = session;
                    request.forwarded = forwardedHeaders;
                    if (tls != null) {
                        // Read off the session HERE, on the turn: the handler runs
                        // on another thread while this one keeps reading and
                        // writing the same session.
                        request.isPeerCertificateVerified();
                    }
                    if (wake == null) {
                        wake = newHttp2Wake(fd);
                    }
                    H2Exchange started = new H2Exchange(stream, request, fd, wake);
                    wake.outstanding.incrementAndGet();
                    // Released when the response is submitted, or by
                    // releaseHttp2Window if it never is.
                    inFlightRequests.incrementAndGet();
                    window.add(started);
                    dispatchHttp2Exchange(started);
                }
                boolean slotFreed = false;
                if (!pipes.isEmpty()) {
                    int before = pipes.size();
                    drainHttp2Pipes(pipes, h2, fd, session);
                    slotFreed = pipes.size() < before;
                }
                // A deferred gRPC call is not held behind an event stream that
                // may stay open for hours: it takes the branch below, which runs
                // it on the turn as gRPC always has (its transport is the turn's
                // own session); the pipes resume draining when it returns.
                if (window.isEmpty() && !pipes.isEmpty() && pendingGrpc == null) {
                    // Only streamed bodies left: wait for their writers or for
                    // the peer's window, then go round and drain again.
                    if (peerGone) {
                        // Nobody to stream to. The finally detaches the writers
                        // rather than waiting: one may be parked in its own code
                        // between events, where it never sees the cancel.
                        break;
                    }
                    awaitHttp2Progress(fd, peerGone, wake, 1000, quiet);
                    int pumped = pumpHttp2(fd, session, h2);
                    peerGone = pumped < 0;
                    quiet = pumped == 0;
                    // Every round, not only after input: output a short write
                    // left pending goes out once the client reads again, at most
                    // a wait later, even while the writer is between events and
                    // the client sends nothing. The pipe's stall deadline bounds
                    // a client that never reads.
                    if (flushHttp2Turn(fd, session, h2)) {
                        stalledSince = 0;
                    } else {
                        long mark = http2PendingMark(fd);
                        long now = System.currentTimeMillis();
                        if (stalledSince == 0 || mark != stalledMark) {
                            stalledSince = now;
                            stalledMark = mark;
                        } else if (now - stalledSince > SOCKET_TIMEOUT_MILLIS) {
                            // Not one byte taken for a socket timeout: the same
                            // deadline a stalled HTTP/1 download gets.
                            peerGone = true;
                        }
                    }
                    continue;
                }
                if (window.isEmpty()) {
                    if (pendingGrpc != null && !peerGone) {
                        Http2.Stream grpc = pendingGrpc;
                        pendingGrpc = null;
                        // Reset while it waited: never enter the handler. Half
                        // closed (1) still wants its reply.
                        if (h2.remoteState(grpc.getId()) >= 0) {
                            serveGrpc(fd, session, h2, grpc, pendingGrpcHeaders);
                            requestsServed.incrementAndGet();
                        }
                        pendingGrpcHeaders = null;
                        continue;
                    }
                    if (slotFreed && !peerGone && !overBudget) {
                        // A streamed body just gave back its slot, and a request
                        // the session already buffered may be waiting for it: it
                        // makes the socket no more readable, so leaving now would
                        // strand it until the client sent something else.
                        continue;
                    }
                    break;
                }
                H2Exchange exchange = takeFinishedHttp2Exchange(window);
                if (exchange == null) {
                    // Nothing finished yet. Run one nobody has started (a busy
                    // pool), or wait a moment and take whatever frames arrived.
                    if (virtualThreads || !runUnclaimedHttp2Exchange(window)) {
                        awaitHttp2Progress(fd, peerGone, wake,
                                virtualThreads ? 1000 : untilUnclaimedDue(window), quiet);
                        if (!peerGone) {
                            int pumped = pumpHttp2(fd, session, h2);
                            peerGone = pumped < 0;
                            quiet = pumped == 0;
                            // The ACKs and WINDOW_UPDATEs the session owes for what
                            // just arrived, response bodies the peer's window now
                            // lets out -- and, every round rather than only after
                            // input, a reply a short write left pending: a client
                            // that resumes reading without sending a frame gives
                            // the turn no input to retry on, and the reply would
                            // wait for the sibling handler. Same stall deadline as
                            // the pipes-only branch above. Not once the read has
                            // found the peer gone: a write to a closed socket would
                            // throw out of the turn past the drain that answers the
                            // handlers still running.
                            if (peerGone) {
                                stalledSince = 0;
                            } else if (flushHttp2Turn(fd, session, h2)) {
                                stalledSince = 0;
                            } else {
                                long mark = http2PendingMark(fd);
                                long now = System.currentTimeMillis();
                                if (stalledSince == 0 || mark != stalledMark) {
                                    stalledSince = now;
                                    stalledMark = mark;
                                } else if (now - stalledSince > SOCKET_TIMEOUT_MILLIS) {
                                    peerGone = true;
                                }
                            }
                        }
                    }
                    continue;
                }
                if (exchange.escaped != null) {
                    exchange.request.release();
                    inFlightRequests.decrementAndGet();
                    Tracing.endServer(exchange.span, -1, exchange.escaped);
                    if (exchange.escaped instanceof Error) {
                        throw (Error) exchange.escaped;
                    }
                    if (exchange.escaped instanceof RuntimeException) {
                        throw (RuntimeException) exchange.escaped;
                    }
                    // A checked exception thrown sneakily past the compiler.
                    throw new RuntimeException(String.valueOf(exchange.escaped));
                }
                stream = exchange.stream;
                Request request = exchange.request;
                Response response = exchange.response;
                Span span = exchange.span;
                Throwable handlerError = exchange.handlerError;
                // -1 until the response has been SUBMITTED to the session, as on the
                // HTTP/1 path: a respond() that throws is a response the peer never
                // got, and must not be reported as the status the handler chose.
                int submittedStatus = -1;
                // The status the peer is actually sent when the session refuses the
                // handler's response and a 503 goes in its place; -1 when it did not.
                int fallbackStatus = -1;
                // Whether the span has been handed to tracedStreams, which then
                // owns ending it.
                boolean spanRegistered = false;
                // Whether a streamed body's H2Pipe now owns the request, which the
                // turn then releases when the pipe settles rather than here.
                boolean piped = false;
                // A streaming body writer runs below, on this thread, and is still
                // this request's code: a stop() it calls must discount it as one
                // from the handler does. Cleared in the finally after submission.
                SERVING_FD.set(Integer.valueOf(fd));
                SERVING_H2.set(Boolean.TRUE);
                try {
                    boolean headOnly = "HEAD".equals(stream.getMethod());
                    List extra = new ArrayList();
                    // RFC 9110 6.6.1: an origin server with a clock MUST send Date, and
                    // the HTTP/1 writer does. This path sent only the content type and
                    // whatever the handler added -- and a handler cannot make up for it,
                    // because "date" is refused as server-owned. Caches were left without
                    // the timestamp they compute freshness and age from.
                    // ONE entry, and a complete line: Http2.headerLines() treats every
                    // element as "name: value" and the native parser drops anything
                    // without a colon. Added as two elements this produced two lines it
                    // ignored, so the header was still absent and nothing failed -- no
                    // test asserted it, which is why the first attempt looked right.
                    extra.add("date: " + currentHttpDate());
                    if (response.extraHeaders != null) {
                        java.util.Iterator it = response.extraHeaders.keySet().iterator();
                        while (it.hasNext()) {
                            Object key = it.next();
                            // A List is several fields of one name -- Set-Cookie is the
                            // header that needs it, since a cookie cannot share a line.
                            Object raw = response.extraHeaders.get(key);
                            List several = raw instanceof List ? (List) raw : null;
                            int count = several == null ? 1 : several.size();
                            for (int each = 0 ; each < count ; each++) {
                                Object value = several == null ? raw : several.get(each);
                                if (key != null && value != null) {
                                    String name = String.valueOf(key);
                                    String text = String.valueOf(value);
                                    // The native side splits this block on '\n', so a newline
                                    // here is another field exactly as it is over HTTP/1.1.
                                    if (isServerOwnedHeader(name)) {
                                        System.err.println("dropped a response header the "
                                                + "server owns: " + sanitizeForLog(name));
                                    } else if (isHeaderName(name) && isHeaderSafe(text)) {
                                        extra.add(name + ": " + text);
                                    } else {
                                        System.err.println("dropped a response header whose name "
                                                + "is not a token or whose value carries a control "
                                                + "character: " + sanitizeForLog(name));
                                    }
                                }
                            }
                        }
                    }
                    String contentType = safeContentType(response.contentType);
                    // The same rule as HTTP/1: a 204, 304 or 1xx carries no body, so
                    // a DATA frame must not follow the headers here either.
                    boolean noBody = headOnly || statusForbidsBody(response.status);
                    if (response.bodyWriter != null && !noBody) {
                        // A streamed body (SSE, chunked output, a generated ZIP) is
                        // written by its BodyWriter on a thread of its own, into a
                        // bounded queue this turn drains into the session. Run here,
                        // the writer held the turn for as long as it streamed -- an
                        // event stream for the life of the page -- and every other
                        // stream on the connection waited behind it, which is #6456
                        // again. See H2Pipe.
                        if (!h2.respondStream(stream.getId(), response.status, contentType, extra)) {
                            response.discard();
                            h2.respond(stream.getId(), 503, "text/plain", refusalHeaders(), null);
                            fallbackStatus = 503;
                        } else {
                            H2Pipe pipe = new H2Pipe(stream.getId(), request, response, fd, wake, //NOPMD CloseResource - owned by its writer thread and drained by this turn
                                    inFlightRequests);
                            pipes.add(pipe);
                            piped = true;
                            dispatchHttp2Pipe(pipe);
                        }
                    } else if (response.fileFd >= 0 && !noBody
                            && Http2.pendingBodyFiles() >= MAX_OPEN_H2_FILES) {
                        // BEFORE submitting, not after. The turn check below stops
                        // this session, but every other session wakes on a control
                        // frame and submits one more first, so the cap was really
                        // "the cap plus one per connection" -- and a peer holding its
                        // window shut can keep waking them. Descriptors are a process
                        // resource and running out stops the server accepting sockets
                        // at all, which is a failure for every client rather than the
                        // one that caused it.
                        //
                        // Answered rather than deferred: the handler has ALREADY
                        // opened the descriptor, so holding the response holds the
                        // very thing being rationed. Closing it and saying so is the
                        // honest answer, and 503 is what it is.
                        StaticFiles.closeFile(response.fileFd);
                        // Even this small explanation is a body, and a body is what
                        // the ceiling refuses. If there is no room for it, the status
                        // alone still has to reach the client -- dropping the whole
                        // response would leave the stream hanging.
                        if (!h2.respond(stream.getId(), 503, "text/plain", refusalHeaders(),
                                asciiBytes("too many files in flight"))) {
                            h2.respond(stream.getId(), 503, "text/plain", refusalHeaders(), null);
                        }
                        fallbackStatus = 503;
                    } else if (response.fileFd >= 0 && !noBody) {
                        // Streamed frame by frame out of the descriptor. Reading the file
                        // in first cost its whole size in the heap plus the same again in
                        // the native copy, so a large enough public file turned one request
                        // into an OutOfMemoryError -- which the catch above does not catch,
                        // because it is an Error. The descriptor belongs to the session
                        // from here, so nothing on this side closes it.
                        if (h2.respondFile(stream.getId(), response.status, contentType,
                                extra, response.fileFd, response.fileOffset, response.fileLength)) {
                            // The session owns it from here and frees it natively.
                            StaticFiles.handOverFile(response.fileFd);
                        } else {
                            // Refused by the descriptor ceiling, which means the
                            // session took NOTHING -- the fd is still ours to close.
                            // The Java-side check above is now an early-out rather
                            // than the enforcement; this is the enforcement, and it
                            // happens in the same step that takes the descriptor.
                            StaticFiles.closeFile(response.fileFd);
                            h2.respond(stream.getId(), 503, "text/plain", refusalHeaders(), null);
                            fallbackStatus = 503;
                        }
                    } else {
                        // A HEAD describes the representation it is not sending, and
                        // that is the whole point of asking: over HTTP/1 this server
                        // reports the real length, so over HTTP/2 it has to as well,
                        // or the same static file answers a size on one protocol and
                        // nothing on the other from one handler. Only for a HEAD --
                        // a bodiless STATUS has no representation to describe, which
                        // is the distinction the HTTP/1 writer already makes.
                        // ... and only where the status permits a length at all. A
                        // HEAD of a 204 must not carry one, which statusForbidsLength
                        // already knows and the HTTP/1 writer already honours -- so
                        // adding it here unconditionally made the SAME response valid
                        // over one protocol and invalid over the other, which is the
                        // exact divergence this fix existed to remove.
                        // The descriptor is NOT closed here, and a review that says
                        // it leaks is reading one branch short: responseBodyFor()
                        // below closes it in a finally, which is the entire reason it
                        // is called on a path that wants no body. Closing it here as
                        // well was measured at exactly one extra close per request --
                        // openStaticFiles ran to -10 over ten HEADs -- and a double
                        // close is worse than the leak it was meant to fix, because
                        // the number is reusable the instant the first close returns
                        // and the second one then lands on whatever took it.
                        if (headOnly && response.bodyWriter == null && !statusForbidsLength(response.status)) {
                            long described;
                            if (response.describedLength >= 0) {
                                described = response.describedLength;
                            } else if (response.fileFd >= 0) {
                                described = response.fileLength;
                            } else if (response.hasDeferredJson) {
                                // respondJson leaves the value UNSERIALISED so the
                                // HTTP/1 writer can render it straight into the
                                // connection's buffer, which means response.body is
                                // empty and measuring it reports zero for a
                                // representation that is not. Rendering it is the only
                                // way to know the length, and describing the
                                // representation is the entire purpose of a HEAD.
                                described = responseBodyFor(response, false).length;
                            } else {
                                described = response.body == null ? 0 : response.body.length;
                            }
                            extra.add("content-length: " + described);
                        }
                        // After the length above, which reads whether there was a
                        // writer: a bodiless answer never runs it, so it is closed.
                        // Only the writer -- responseBodyFor closes a file itself.
                        response.releaseWriter();
                        byte[] h2Body = responseBodyFor(response, noBody);
                        int bodyBytes = h2Body == null ? 0 : h2Body.length;
                        // The RESERVATION is the check. Testing the counter here and
                        // allocating inside respond() is two steps with a gap: two
                        // sessions being processed at once both read the total below
                        // the ceiling and then both allocate, so the real peak was the
                        // limit plus a body for every concurrent responder. respond()
                        // reserves and allocates in the same step natively, and
                        // answers false having taken nothing when the body would
                        // cross the ceiling.
                        // No liveness check is needed for a stream the peer reset
                        // while its handler ran: nghttp2 queues a response for a
                        // closed stream and drops it at send time (STREAM_CLOSED,
                        // not a session error), so the siblings are unaffected.
                        // http2PeerResetOfARunningStreamSparesItsSiblings holds it.
                        if (!h2.respond(stream.getId(), response.status, contentType, extra,
                                h2Body)) {
                            // Bodiless, because the reason for refusing is that there
                            // is no room for bodies. An explanatory body here is the
                            // one allocation that must not be attempted.
                            h2.respond(stream.getId(), 503, "text/plain", refusalHeaders(), null);
                            fallbackStatus = 503;
                        } else {
                            queuedBodyBytes += bodyBytes;
                        }
                    }
                    // What the peer received: the 503 that replaced a refused response
                    // is what the client saw, and the span must say so -- recording the
                    // handler's 200 hid exactly the overload a trace is read to find.
                    submittedStatus = fallbackStatus > 0 ? fallbackStatus : response.status;
                    requestsServed.incrementAndGet();
                    if (span != null) {
                        // Registered NOW, before the flush just below can run: that
                        // flush may close this very stream, and settling consumes its
                        // one close notification. Registered after it -- in the finally
                        // -- the span missed that notification and stayed open until
                        // the whole connection went.
                        Tracing.leave(span);
                        tracedStreams(fd).put(Integer.valueOf(stream.getId()),
                                new Object[] {span, Integer.valueOf(submittedStatus), handlerError});
                        spanRegistered = true;
                    }
                    if (queuedBodyBytes > MAX_QUEUED_H2_BODY_BYTES
                            || Http2.pendingBodyFiles() > MAX_OPEN_H2_FILES
                            || Http2.pendingBodyBytesAll() > MAX_OPEN_H2_BODY_BYTES) {
                        flushHttp2Turn(fd, session, h2);
                        settleHttp2Spans(fd, h2);
                        // What the flush could NOT write, not zero. nghttp2 pulls
                        // from a submitted body only as the peer's flow-control
                        // window allows, so a client that simply stops sending
                        // WINDOW_UPDATE makes every flush a no-op while the bodies
                        // stay retained. Zeroing a turn-local counter against that
                        // bounds nothing: the advertised stream concurrency times a
                        // large endpoint is hundreds of megabytes of native buffers
                        // held for a client that is reading none of it.
                        queuedBodyBytes = h2.pendingBodyBytes();
                        if (queuedBodyBytes > MAX_QUEUED_H2_BODY_BYTES
                                || Http2.pendingBodyFiles() > MAX_OPEN_H2_FILES
                                || Http2.pendingBodyBytesAll() > MAX_OPEN_H2_BODY_BYTES) {
                            // Still over after a real attempt to write, so the peer
                            // is not draining. Leave the rest of the ready requests
                            // where they are -- their inbound bodies are already
                            // capped by the session limit -- and end the turn. The
                            // WINDOW_UPDATE that unblocks this connection wakes it
                            // again, and a peer that sends nothing at all is closed
                            // by the idle deadline rather than held forever.
                            // The handlers already running still get their answers
                            // submitted (a refused body becomes a bodiless 503);
                            // streams not yet taken wait for the next turn.
                            overBudget = true;
                            // Those not started yet are refused rather than run:
                            // REFUSED_STREAM tells the peer nothing was done, so
                            // it may send them again later -- where a handler run
                            // now could only answer with a bodiless 503 after its
                            // side effects had happened.
                            refuseUnclaimedHttp2Exchanges(window, h2);
                        }
                    }
                } finally {
                    // Held until the response has been SUBMITTED, not merely produced.
                    // Releasing it after the handler let stop() see no work in flight
                    // while this thread was still about to call into nghttp2 -- so the
                    // deadline sweep could close the descriptor and free the session
                    // underneath it, which truncates the response at best.
                    if (!piped) {
                        request.release();
                        inFlightRequests.decrementAndGet();
                    }
                    SERVING_FD.set(null);
                    SERVING_H2.set(null);
                    if (span != null && !spanRegistered) {
                        // Submitting threw before the span was registered above. Not
                        // current any more, so the next stream's span is not its
                        // child.
                        Tracing.leave(span);
                        if (submittedStatus < 0) {
                            // Nothing was submitted, so no stream close will ever
                            // report on it: it failed here.
                            Tracing.endServer(span, -1, handlerError);
                        } else {
                            tracedStreams(fd).put(Integer.valueOf(stream.getId()),
                                    new Object[] {span, Integer.valueOf(submittedStatus),
                                            handlerError});
                        }
                    }
                }
                if (!window.isEmpty() || !pipes.isEmpty()) {
                    // Out now, not after the slowest handler in the window -- or
                    // after a streamed body that may stay open for minutes.
                    flushHttp2Turn(fd, session, h2);
                    settleHttp2Spans(fd, h2);
                }
            }
            if (peerGone) {
                drop(fd);
                return;
            }
            flushHttp2Turn(fd, session, h2);
            settleHttp2Spans(fd, h2);
            if (!h2.isAlive()) {
                drop(fd);
                return;
            }
            ServerSocket.setBlocking(fd, false);
            if (!virtualThreads && http2Pending.containsKey(Integer.valueOf(fd))) {
                // Output the client has not taken: wake for room as well as for
                // frames. Each turn's flush writes more; the deadline restarts.
                publishAndArm(fd, System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS,
                        CONN_EVENTS | Reactor.WRITE);
            } else {
                armConnection(fd, false);
            }
        } catch (IOException err) {
            trace("fd=" + fd + " http/2 failed: " + err);
            drop(fd);
        } catch (RuntimeException err) {
            // Every failure ends the session the same way, not only an I/O one.
            trace("fd=" + fd + " http/2 failed: " + err);
            drop(fd);
        } finally {
            releaseHttp2Pipes(pipes);
            releaseHttp2Window(window);
            closeHttp2Wake(wake);
            http2Turns.decrementAndGet();
        }
    }

    /// Server spans of HTTP/2 responses submitted but not yet fully sent, per
    /// connection and then per stream id: each an Object\[\] {span, submitted status,
    /// handler error}. A response is sent in full only when its stream CLOSES --
    /// nghttp2 pulls a body only as the peer's flow-control window allows, so a
    /// large one finishes turns after it was submitted -- and a stream the peer
    /// resets never is. Ending the span at submission, or at the first flush,
    /// reported a success for a response the peer never got. The HTTP/1 path keeps
    /// its span open through the write for the same reason.
    private final Map http2Spans = java.util.Collections.synchronizedMap(new java.util.HashMap());

    private Map tracedStreams(int fd) {
        Integer key = Integer.valueOf(fd);
        synchronized (http2Spans) {
            Map streams = (Map) http2Spans.get(key);
            if (streams == null) {
                streams = java.util.Collections.synchronizedMap(new java.util.HashMap());
                http2Spans.put(key, streams);
            }
            return streams;
        }
    }

    /// Ends the spans of the streams that closed, after a flush put their final
    /// frames on the socket: with the status sent when the stream closed cleanly,
    /// as the failed write HTTP/1 reports (-1) when it was reset.
    private void settleHttp2Spans(int fd, Http2 h2) {
        int[] closed = h2.closedStreams();
        if (closed == null) {
            return;
        }
        Map streams = (Map) http2Spans.get(Integer.valueOf(fd));
        if (streams == null) {
            return;
        }
        for (int iter = 0 ; iter + 1 < closed.length ; iter += 2) {
            Object entry = streams.remove(Integer.valueOf(closed[iter]));
            if (entry instanceof Object[]) {
                endHttp2Span((Object[]) entry, closed[iter + 1] == 0);
            }
        }
    }

    /// Every span still open on a connection that is going away: none was sent in full.
    private void abandonHttp2Spans(int fd) {
        Object streams = http2Spans.remove(Integer.valueOf(fd));
        if (!(streams instanceof Map)) {
            return;
        }
        synchronized (streams) {
            java.util.Iterator it = ((Map) streams).values().iterator();
            while (it.hasNext()) {
                Object entry = it.next();
                if (entry instanceof Object[]) {
                    endHttp2Span((Object[]) entry, false);
                }
            }
            ((Map) streams).clear();
        }
    }

    private static void endHttp2Span(Object[] entry, boolean sent) {
        if (!(entry[0] instanceof Span)) {
            return;
        }
        int status = sent && entry[1] instanceof Integer ? ((Integer) entry[1]).intValue() : -1;
        Tracing.endServer((Span) entry[0], status,
                entry[2] instanceof Throwable ? (Throwable) entry[2] : null);
    }

    /// Rethrows what a handler threw when the process cannot go on serving
    /// after it; anything else becomes a 500.
    ///
    /// As Spring Boot's embedded Tomcat does: a handler's Error -- an
    /// AssertionError, a NoClassDefFoundError, a StackOverflowError out of a
    /// deep recursion -- is answered 500 like any exception, where it used to
    /// drop the connection with no answer at all. What Tomcat rethrows,
    /// VirtualMachineError other than a stack overflow, is rethrown here too:
    /// after running out of memory there is nothing a 500 can promise.
    /// Reports a handler that failed, WITH its stack trace: the message alone
    /// names the exception but not where it was thrown, and finding that then
    /// took a debugger (#6184).
    static void handlerFailed(Throwable err) {
        System.err.println("handler failed: " + err);
        err.printStackTrace();
    }

    static void rethrowIfFatal(Throwable err) {
        if (err instanceof VirtualMachineError && !(err instanceof StackOverflowError)) {
            throw (VirtualMachineError) err;
        }
    }

    /// The HTTP/2 connection preface, sent by a client that opens with h2.
    private static final byte[] HTTP2_PREFACE = prefaceBytes();

    private static byte[] prefaceBytes() {
        try {
            return "PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes("UTF-8");
        } catch (IOException err) {
            return new byte[0];
        }
    }

    /// True while what has arrived is still consistent with the preface. Lets the
    /// read loop stop early on an ordinary request rather than waiting for 24 bytes
    /// that will never match -- "GET / HTTP/1.1" diverges at the second character.
    private static boolean startsWithPrefacePrefix(Conn conn) {
        int have = Math.min(conn.available(), HTTP2_PREFACE.length);
        for (int iter = 0 ; iter < have ; iter++) {
            if (conn.buffer[conn.pos + iter] != HTTP2_PREFACE[iter]) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesPreface(Conn conn) {
        for (int iter = 0 ; iter < HTTP2_PREFACE.length ; iter++) {
            if (conn.buffer[conn.pos + iter] != HTTP2_PREFACE[iter]) {
                return false;
            }
        }
        return true;
    }

    /// Lets the handler a server is started with hand it a gRPC server, which
    /// then answers every gRPC call on an HTTP/2 stream.
    interface GrpcHosting {
        /// The gRPC server, or null when the application has none.
        com.codename1.backend.grpc.GrpcServer grpcServer();
    }

    /// Serves one gRPC call on an HTTP/2 stream. Without a gRPC server the call
    /// is answered UNIMPLEMENTED, as a gRPC client expects, never a 404 page.
    private void serveGrpc(int fd, long session, Http2 h2, Http2.Stream stream, Map headers) {
        com.codename1.backend.grpc.GrpcServer grpc = handler instanceof GrpcHosting
                ? ((GrpcHosting) handler).grpcServer() : null;
        Map<String, String> lines = new LinkedHashMap<String, String>();
        for (Object o : headers.entrySet()) {
            Map.Entry e = (Map.Entry) o;
            Object k = e.getKey();
            Object v = e.getValue();
            if (k != null && v != null) {
                lines.put(String.valueOf(k), String.valueOf(v));
            }
        }
        H2GrpcTransport transport = new H2GrpcTransport(fd, session, h2, stream.getId());
        if (grpc == null) {
            grpc = new com.codename1.backend.grpc.GrpcServer();
        }
        String path = stream.getPath();
        grpc.serve(transport, path == null ? "/" : path, lines);
        try {
            flushHttp2(fd, session, h2);
        } catch (IOException gone) {
            trace("fd=" + fd + " gRPC flush failed: " + gone);
        }
    }

    /// One gRPC call over an HTTP/2 stream. Reading waits for the peer by
    /// reading the connection, which also takes in other streams' frames; they
    /// are served when this call ends.
    private final class H2GrpcTransport implements com.codename1.backend.grpc.GrpcServerTransport {
        private final int fd;
        private final long session;
        private final Http2 h2;
        private final int id;
        private final byte[] incoming = new byte[16384];

        H2GrpcTransport(int fd, long session, Http2 h2, int id) {
            this.fd = fd;
            this.session = session;
            this.h2 = h2;
            this.id = id;
        }

        @Override
        public byte[] read() throws IOException {
            for (;;) {
                byte[] data = h2.takeData(id);
                if (data != null && data.length > 0) {
                    return data;
                }
                int state = h2.remoteState(id);
                if (state > 0) {
                    data = h2.takeData(id);
                    return data != null && data.length > 0 ? data : null;
                }
                if (state < 0) {
                    throw new IOException("the gRPC stream was reset");
                }
                pump();
            }
        }

        private void pump() throws IOException {
            flushHttp2(fd, session, h2);
            int n = readFrom(fd, session, incoming, 0, incoming.length);
            if (n <= 0) {
                throw new IOException("HTTP/2 connection closed");
            }
            h2.receive(incoming, 0, n);
        }

        private void drain() throws IOException {
            for (;;) {
                flushHttp2(fd, session, h2);
                int pending = h2.streamPending(id);
                if (pending < 0) {
                    throw new IOException("the gRPC stream was reset");
                }
                if (pending == 0) {
                    return;
                }
                int n = readFrom(fd, session, incoming, 0, incoming.length);
                if (n <= 0) {
                    throw new IOException("HTTP/2 connection closed");
                }
                h2.receive(incoming, 0, n);
            }
        }

        @Override
        public void sendHeaders(String contentType, List<String> lines) throws IOException {
            if (!h2.respondStream(id, 200, contentType, new ArrayList(lines))) {
                throw new IOException("over the response body budget");
            }
        }

        @Override
        public void send(byte[] data) throws IOException {
            int at = 0;
            while (at < data.length) {
                int len = Math.min(16384, data.length - at);
                byte[] chunk = new byte[len];
                System.arraycopy(data, at, chunk, 0, len);
                h2.streamChunk(id, chunk, len, false);
                drain();
                at += len;
            }
        }

        @Override
        public void finish(List<String> trailers) throws IOException {
            if (trailers == null) {
                h2.streamChunk(id, new byte[0], 0, true);
            } else {
                h2.streamEnd(id, new ArrayList(trailers));
            }
            flushHttp2(fd, session, h2);
        }

        @Override
        public void trailersOnly(String contentType, List<String> lines) throws IOException {
            h2.respond(id, 200, contentType, new ArrayList(lines), null);
            flushHttp2(fd, session, h2);
        }

        @Override
        public boolean isCancelled() {
            return h2.remoteState(id) < 0;
        }
    }

    /// Pool mode: HTTP/2 output a slow client has not taken yet, per fd -- a
    /// list of byte[] whose first is written from `http2PendingAt`.
    private final Map http2Pending = java.util.Collections.synchronizedMap(new java.util.HashMap());

    private static final class H2Pending {
        final List chunks = new ArrayList();
        int at;
        /// Bytes written since this fd's output first backed up. Carried over
        /// when a batch drains and the next one backs up in turn, so it moves
        /// whenever a flush writes anything at all.
        long written;
    }

    /// How much of the fd's backed-up output has been written, so a turn can
    /// tell a slow client from one that takes nothing at all. Bytes written,
    /// not bytes left: a flush that finishes one batch and leaves an equal
    /// remainder of the next still made progress.
    private long http2PendingMark(int fd) {
        H2Pending pending = (H2Pending) http2Pending.get(Integer.valueOf(fd));
        return pending == null ? 0 : pending.written;
    }

    /// Writes what the socket takes now of the pending output and of whatever
    /// the session has ready; keeps the rest. True when nothing is left over.
    /// Every flush -- this and the blocking one -- writes the pending bytes
    /// first, so frames always leave in the order the session made them.
    private boolean flushHttp2Turn(int fd, long session, Http2 h2) throws IOException {
        if (virtualThreads) {
            flushHttp2(fd, session, h2);
            return true;
        }
        try {
            return flushHttp2TurnOrFail(fd, session, h2);
        } catch (IOException err) {
            failHttp2Transport(fd);
            throw err;
        }
    }

    /// Old output first, and new output only once the old is all on the
    /// socket: one native batch at most is ever held here, whatever the
    /// backpressure. Draining every batch up front copied the session's output
    /// into Java arrays the native body budget no longer counted, so a client
    /// that stopped reading grew them without bound. Undrained, the frames stay
    /// in the session, under its own budgets and the peer's flow control.
    private boolean flushHttp2TurnOrFail(int fd, long session, Http2 h2) throws IOException {
        Integer key = Integer.valueOf(fd);
        H2Pending pending = (H2Pending) http2Pending.get(key);
        long written = 0;
        if (pending != null) {
            written = pending.written;
            while (!pending.chunks.isEmpty()) {
                byte[] chunk = (byte[]) pending.chunks.get(0);
                int n = session != 0 ? Tls.writeNow(session, chunk, pending.at, chunk.length - pending.at)
                                     : ServerSocket.writeNow(fd, chunk, pending.at, chunk.length - pending.at);
                pending.at += n;
                written += Math.max(0, n);
                pending.written = written;
                if (pending.at < chunk.length) {
                    return false;
                }
                pending.chunks.remove(0);
                pending.at = 0;
            }
            http2Pending.remove(key);
        }
        byte[] out = h2.drain();
        while (!isEmpty(out)) {
            int n = session != 0 ? Tls.writeNow(session, out, 0, out.length)
                                 : ServerSocket.writeNow(fd, out, 0, out.length);
            written += Math.max(0, n);
            if (n < out.length) {
                pending = new H2Pending();
                pending.chunks.add(out);
                pending.at = n;
                pending.written = written;
                http2Pending.put(key, pending);
                return false;
            }
            out = h2.drain();
        }
        return true;
    }

    /// A write on an HTTP/2 connection failed, possibly partway through a
    /// frame. The peer may now be waiting for the rest of it, so nothing more
    /// can be framed on this connection -- resetting one stream is not enough.
    /// Shut it down both ways; its next turn finds it dead and drops it.
    private void failHttp2Transport(int fd) {
        http2Pending.remove(Integer.valueOf(fd));
        ServerSocket.shutdown(fd);
    }

    /// The native session's drain() returns null when it has nothing.
    private static boolean isEmpty(byte[] data) {
        return data == null || data.length == 0;
    }

    private void flushHttp2(int fd, long session, Http2 h2) throws IOException {
        try {
            H2Pending pending = (H2Pending) http2Pending.remove(Integer.valueOf(fd));
            if (pending != null) {
                for (int iter = 0 ; iter < pending.chunks.size() ; iter++) {
                    byte[] chunk = (byte[]) pending.chunks.get(iter);
                    int from = iter == 0 ? pending.at : 0;
                    writeTo(fd, session, chunk, from, chunk.length - from);
                }
            }
            byte[] out = h2.drain();
            while (out != null && out.length > 0) {
                writeTo(fd, session, out, 0, out.length);
                out = h2.drain();
            }
        } catch (IOException err) {
            // A timed-out or failed write may have sent part of a frame; see
            // failHttp2Transport. The stream's handler still sees the error.
            failHttp2Transport(fd);
            throw err;
        }
    }

    /// Whether this status ends the response at the header section.
    ///
    /// RFC 9110: a 1xx, 204 or 304 response carries no body, and a client stops
    /// reading at the blank line. Writing one anyway does not merely waste bytes
    /// -- on a keep-alive connection the client reads those bytes as the start of
    /// the NEXT response, and everything after that on the connection is
    /// misframed. Only HEAD used to be treated this way.
    static boolean statusForbidsBody(int status) {
        // 205 belongs here with 204: RFC 9110 15.3.6 says a Reset Content
        // response cannot contain content and is terminated by the first empty
        // line, so a handler that returns bytes with it desynchronises a
        // keep-alive connection exactly the way a 204 with bytes does.
        return status == 204 || status == 205 || status == 304
                || (status >= 100 && status < 200);
    }

    /// Whether this status must not carry Content-Length at all.
    ///
    /// RFC 9110 6.4.1 makes that a MUST NOT for 1xx and 204.
    ///
    /// 304 is here too, which is a correction. The rule for one is not that it
    /// carries no length but that any length it carries must describe the
    /// SELECTED REPRESENTATION -- what a 200 for the same request would have
    /// sent. Nothing here knows that: a 304 is built by StaticFiles as
    /// Response.empty, so the only figure available is zero, and sending
    /// "Content-Length: 0" tells the cache the file it just validated is empty.
    /// The header is optional on a 304, so omitting it is both correct and the
    /// only honest answer available.
    static boolean statusForbidsLength(int status) {
        return status == 204 || status == 304 || (status >= 100 && status < 200);
    }

    /// The response body as bytes. A file-backed response cannot use sendfile on an
    /// HTTP/2 connection -- the bytes have to become DATA frames, which means they
    /// have to be produced here -- so it is read in, and the descriptor is released
    /// either way.
    private byte[] responseBodyFor(Response response, boolean headOnly) throws IOException {
        if (response.fileFd < 0) {
            if (headOnly) {
                return new byte[0];
            }
            if (response.hasDeferredJson) {
                // respondJson and jsonValue leave the value unserialised so the HTTP/1.1
                // writer can render it straight into the connection's reusable buffer.
                // There is no such buffer here -- the bytes have to become DATA frames --
                // so they are built as their own array. Without this the body is empty,
                // and the same handler that works over HTTP/1.1 answers HTTP/2 with
                // nothing at all.
                return response.deferredJsonBytes();
            }
            return response.body;
        }
        try {
            if (headOnly) {
                return new byte[0];
            }
            // Reached only when the caller has no streaming path to offer. The HTTP/2
            // caller does -- see respondFile -- and comes here for HEAD alone, where
            // the point of this branch is the close below.
            return StaticFiles.readAll(response.fileFd, response.fileOffset, response.fileLength);
        } finally {
            StaticFiles.closeFile(response.fileFd);
        }
    }

    /// True for the fields whose values this server decides.
    ///
    /// A handler that sets Content-Length or Transfer-Encoding through extraHeaders
    /// gets it serialised AFTER the server's own, so the response carries two
    /// answers to "where does the body end". A client and a proxy may pick
    /// different ones, which desynchronises everything after it on that connection
    /// -- request smuggling, and cache poisoning when the map came from the request.
    /// Connection is the same: the server decides keep-alive from the request and
    /// the framing follows from that.
    ///
    /// Dropped rather than merged. There is no sensible merge of two lengths, and a
    /// handler wanting a different body should return a different body.
    static boolean isServerOwnedHeader(String name) {
        return "content-length".equalsIgnoreCase(name)
                || "transfer-encoding".equalsIgnoreCase(name)
                || "connection".equalsIgnoreCase(name)
                || "content-type".equalsIgnoreCase(name)
                || "date".equalsIgnoreCase(name);
    }

    /// The content type to serialise: the handler's, or the default.
    ///
    /// Validated with the same rule as every other header value. Response.respond and
    /// the public Response constructor both take this from the handler, so it can
    /// carry request-derived text just as extraHeaders can -- guarding one and not
    /// the other left the same response-splitting hole open through a different
    /// argument. A rejected type falls back rather than being dropped, because a
    /// response without Content-Type is its own problem.
    static String safeContentType(String contentType) {
        if (contentType == null) {
            return DEFAULT_CONTENT_TYPE;
        }
        if (isHeaderSafe(contentType)) {
            return contentType;
        }
        System.err.println("replaced a content type containing a control character: "
                + sanitizeForLog(contentType));
        return DEFAULT_CONTENT_TYPE;
    }

    // True when this text can go into a response head as it stands.
    //
    // CR and LF end a field; NUL truncates it in every C call underneath. None of
    // the three can appear in a header name or value, and a header carrying one is
    // either a bug or an injection attempt -- neither is worth serialising.

    /// True when this is a field NAME as HTTP defines one: a non-empty run of
    /// tchar (RFC 9110 5.6.2). isHeaderSafe is the right rule for a value and
    /// the wrong one for a name -- a space, tab or colon passes it and still
    /// produces a field line no peer reads the way the handler meant. A leading
    /// space is worse than merely malformed: over HTTP/1 that is obsolete line
    /// folding, so the name and value are appended to the PREVIOUS header
    /// instead of forming their own. Over HTTP/2 nghttp2 rejects the name, and
    /// that can cost the whole response rather than the one header.
    static boolean isHeaderName(String name) {
        if (name.length() == 0) {
            return false;
        }
        for (int iter = 0 ; iter < name.length() ; iter++) {
            char c = name.charAt(iter);
            boolean tchar = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '!' || c == '#' || c == '$' || c == '%' || c == '&'
                    || c == '\'' || c == '*' || c == '+' || c == '-' || c == '.'
                    || c == '^' || c == '_' || c == '`' || c == '|' || c == '~';
            if (!tchar) {
                return false;
            }
        }
        return true;
    }

    /// Whether this value may be written as a field value.
    ///
    /// RFC 9110's field-value carries HTAB, SP, VCHAR (0x21-0x7E) and obs-text
    /// (0x80-0xFF). Every other C0 character, and DEL, is a delimiter to somebody:
    /// over HTTP/1 they produce a malformed field, and an HTTP/2 submission
    /// carrying one can be rejected outright and take the whole response with it.
    ///
    /// THE TEST IS ON THE BYTE THAT WILL BE EMITTED, not on the char, and that is
    /// the part worth reading twice. Both writers narrow with a plain cast --
    /// Buffer.put does out\[n\] = (byte)charAt(i), and asciiBytes the same -- so
    /// '\u010A' is not '\n' to a char comparison and is byte 0x0A on the wire.
    /// The old rule tested \r, \n and NUL as CHARS and so passed it. A handler
    /// reflecting a query parameter into a header -- exactly the shape this guard
    /// exists for -- therefore turned ?v=%C4%8A into a real newline in the header
    /// block, which is response splitting and a cache-poisoning primitive: the
    /// defect the comment beside the caller says is being prevented. Anything
    /// above 0xFF cannot be spelled in one byte at all and is refused for the same
    /// reason rather than being narrowed into whatever it happens to alias.
    static boolean isHeaderSafe(String value) {
        for (int iter = 0 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            if (c == '\t') {
                continue;
            }
            if (c < 0x20 || c == 0x7f || c > 0xff) {
                return false;
            }
        }
        return true;
    }

    // The same question for an h2 :path, which arrives already decoded into a
    // String rather than as a slice of the read buffer.
    //
    // Re-encoding to UTF-8 first is what makes the two agree: a literal
    // non-ASCII character in the path is text that came from valid bytes and
    // re-encodes to valid bytes, while the percent escapes -- the only part that
    // can be malformed -- decode and are checked exactly as they are on the
    // HTTP/1 side.

    /// Whether a request target carries a raw '#'.
    ///
    /// A FRAGMENT IS NOT PART OF A REQUEST TARGET. RFC 9110 7.1 says a client must
    /// not send one, and nothing downstream agrees on what to do when it arrives:
    /// this server's path ends at '?' alone, so "/users/123#x" bound a path
    /// variable of "123#x", while an intermediary that strips the fragment
    /// forwards "/users/123" and gets a different answer out of the same server.
    /// That difference is the whole reason the targets are canonicalized at all.
    ///
    /// Refused rather than trimmed. Trimming would make this server the one
    /// that quietly decided the client meant something else, which is the same
    /// mistake in the other direction.
    ///
    /// The escape is untouched: %23 is an ordinary character in a path segment
    /// and decodes long after the routing is done.
    private static boolean targetHasFragment(byte[] raw, int from, int to) {
        for (int iter = from ; iter < to ; iter++) {
            if (raw[iter] == '#') {
                return true;
            }
        }
        return false;
    }

    /// The same question for an h2 :path, which arrives as a String.
    private static boolean targetHasFragment(String target) {
        return target != null && target.indexOf('#') >= 0;
    }

    private static boolean targetDecodesToUtf8(String target) {
        if (target == null) {
            return true;
        }
        // NO "%" FAST PATH HERE. The byte version's was corrected to test for pure
        // ASCII rather than for the absence of an escape, and this one was left
        // behind -- so a raw malformed octet in an h2 :path was refused on the
        // HTTP/1 side and served on this one, which is the divergence the whole
        // check exists to close. The byte version below does the deciding; this
        // only has to hand it the right bytes.

        // NARROWED, not re-encoded. The h2 natives build this String one char per
        // OCTET, exactly as the HTTP/1 parser reads its bytes, and byteAt() takes
        // it back apart the same way -- so getBytes("UTF-8") would have re-encoded
        // each of those chars and validated something the server never received.
        byte[] raw = new byte[target.length()];
        for (int iter = 0 ; iter < raw.length ; iter++) {
            char c = target.charAt(iter);
            if (c > 0xff) {
                // Not a byte any wire could have delivered under that
                // representation, so it cannot be a target this server parsed.
                return false;
            }
            raw[iter] = (byte) c;
        }
        return targetDecodesToUtf8(raw, 0, raw.length);
    }

    /// Whether the request target's percent escapes decode to valid UTF-8.
    ///
    /// Decodes exactly as Request.percentDecode does, so the two cannot disagree
    /// about what the handler will see. '+' is not folded to a space here because
    /// both are ASCII and neither changes whether the run is valid UTF-8.
    ///
    /// A target with no '%' in it cannot decode to anything but itself, so the
    /// scan for one is the whole cost on the overwhelming majority of requests and
    /// nothing is allocated for them.
    private static boolean targetDecodesToUtf8(byte[] raw, int from, int to) {
        boolean inspect = false;
        for (int iter = from ; iter < to ; iter++) {
            int c = raw[iter] & 0xff;
            // A RAW CONTROL BYTE IS NOT A TARGET. RFC 9110 excludes CTL from a
            // URI, so anything below 0x20 or DEL arrives only from a client that
            // means something by it -- and this runs after the request line was
            // split on spaces, so CR and LF cannot reach here anyway.
            if (c < 0x20 || c == 0x7f) {
                return false;
            }
            // The fast path is PURE ASCII, not merely unescaped. The version this
            // replaces returned true for any target with no '%' in it, reasoning
            // that nothing without an escape can decode to anything but itself --
            // true, and beside the point, because "itself" is not necessarily
            // valid UTF-8. A raw 0xC3 followed by '(' is a truncated sequence
            // sitting on the wire with no escape anywhere, and it decoded to
            // U+FFFD exactly as "%C3%28" did, aliasing the same legitimate
            // spelling this check exists to keep distinct.
            if (c == '%' || c >= 0x80) {
                inspect = true;
            }
        }
        if (!inspect) {
            return true;
        }
        byte[] out = new byte[to - from];
        int length = 0;
        int pos = from;
        while (pos < to) {
            int c = raw[pos] & 0xff;
            if (c == '%') {
                // EVERY '%' INTRODUCES TWO HEX DIGITS, or the target is malformed.
                // RFC 3986 leaves no other reading, and this used to fall through
                // and copy the '%' as a literal byte -- which is valid UTF-8, so
                // /?name=%ZZ and /x%2 were accepted here and handed to a
                // hand-written handler's queryParam() as themselves. The generated
                // routers and StaticFiles both refuse them, so one target was
                // rejected or served depending on which kind of handler sat behind
                // it, and an intermediary that normalises escapes could disagree
                // with all three.
                if (pos + 2 >= to) {
                    return false;
                }
                int hi = Request.hexDigit(raw[pos + 1] & 0xff);
                int lo = Request.hexDigit(raw[pos + 2] & 0xff);
                if (hi < 0 || lo < 0) {
                    return false;
                }
                out[length++] = (byte) ((hi << 4) | lo);
                pos += 3;
                continue;
            }
            out[length++] = (byte) c;
            pos++;
        }
        return Utf8.isValid(out, 0, length);
    }

    /// Whether `[from, to)` is an RFC 3986 IPv6address.
    ///
    /// Eight groups of one to four hex digits, at most one "::" standing for a
    /// run of zero groups, and an optional dotted-quad tail that counts as the
    /// last two. IPvFuture ("v1.xyz") is refused: nothing sends it, and accepting
    /// a form this server cannot route is how the whitelist got here.
    ///
    /// An RFC 6874 zone id is refused too, for the same reason -- "%25eth0"
    /// after the address is not something a Host field carries to an origin
    /// server, and the escape-shaped syntax made it the one place a percent could
    /// appear inside brackets.
    private static boolean isIpv6Literal(String value, int from, int to) {
        if (to <= from) {
            return false;
        }
        int pos = from;
        int groups = 0;
        boolean compressed = false;
        if (value.charAt(pos) == ':') {
            // A leading colon is only legal as the first half of "::".
            if (pos + 1 >= to || value.charAt(pos + 1) != ':') {
                return false;
            }
            compressed = true;
            pos += 2;
            if (pos == to) {
                return true;                       // "::" alone is the any address
            }
        }
        while (pos < to) {
            int start = pos;
            int digits = 0;
            while (pos < to && digits < 4 && Hex.digit(value.charAt(pos)) >= 0) {
                pos++;
                digits++;
            }
            if (pos < to && value.charAt(pos) == '.') {
                // A dotted-quad tail ends the address and fills two groups.
                if (!isIpv4Literal(value, start, to)) {
                    return false;
                }
                groups += 2;
                break;
            }
            if (digits == 0) {
                return false;
            }
            groups++;
            if (pos == to) {
                break;
            }
            if (value.charAt(pos) != ':') {
                return false;                      // a fifth hex digit, or junk
            }
            pos++;
            if (pos < to && value.charAt(pos) == ':') {
                if (compressed) {
                    return false;                  // only one "::" may appear
                }
                compressed = true;
                pos++;
                if (pos == to) {
                    break;                         // a trailing "::" is legal
                }
            } else if (pos == to) {
                return false;                      // a trailing single colon is not
            }
        }
        return compressed ? groups < 8 : groups == 8;
    }

    /// Whether `[from, to)` is a dotted quad, each part 0-255 and unpadded.
    private static boolean isIpv4Literal(String value, int from, int to) {
        int parts = 0;
        int pos = from;
        while (pos < to) {
            int start = pos;
            int n = 0;
            while (pos < to && value.charAt(pos) >= '0' && value.charAt(pos) <= '9') {
                n = n * 10 + (value.charAt(pos) - '0');
                pos++;
            }
            int digits = pos - start;
            // "01" is not a dec-octet: RFC 3986 spells the leading-zero forms out
            // and none of them has one, which is also what stops an octal reading.
            if (digits < 1 || digits > 3 || n > 255
                    || (digits > 1 && value.charAt(start) == '0')) {
                return false;
            }
            parts++;
            if (pos == to) {
                break;
            }
            if (value.charAt(pos) != '.') {
                return false;
            }
            pos++;
            if (pos == to) {
                return false;                      // a trailing dot
            }
        }
        return parts == 4;
    }

    /// Whether `at` is a '%' followed by two hex digits.
    private static boolean isPercentTriplet(String value, int at) {
        return at + 2 < value.length()
                && Hex.digit(value.charAt(at + 1)) >= 0
                && Hex.digit(value.charAt(at + 2)) >= 0;
    }

    /// Whether this is a legal HTTP authority: a host, bracketed if it is an IPv6
    /// literal, optionally followed by ":" and a port.
    ///
    /// Userinfo is the part that matters. RFC 9110 excludes it from an HTTP
    /// authority, and "Host: user@internal" is how one request is made to mean one
    /// thing to a parser that takes the whole string and another to a parser that
    /// reads only what follows the '@'.
    private static boolean isAuthority(String value) {
        if (value.length() == 0) {
            return false;
        }
        int hostEnd;
        if (value.charAt(0) == '[') {
            int close = value.indexOf(']');
            if (close < 2) {
                return false;
            }
            // PARSED, not character-whitelisted. Accepting any run of hex digits,
            // colons and dots took "[.]" and "[1:]" for IPv6 literals -- neither
            // is one, and a frontend that parses them rejects the request this
            // server then routed on.
            if (!isIpv6Literal(value, 1, close)) {
                return false;
            }
            hostEnd = close + 1;
        } else {
            hostEnd = value.indexOf(':');
            if (hostEnd < 0) {
                hostEnd = value.length();
            }
            if (hostEnd == 0) {
                return false;
            }
            for (int iter = 0 ; iter < hostEnd ; iter++) {
                char c = value.charAt(iter);
                if (c == '%') {
                    // pct-encoded is "%" HEXDIG HEXDIG, and accepting a bare '%'
                    // as an ordinary character meant "bad%zz.example" passed here
                    // -- an authority a conforming frontend rejects or normalises,
                    // which is the same proxy-versus-origin disagreement this
                    // validator exists to close, reintroduced one level down.
                    if (!isPercentTriplet(value, iter)) {
                        return false;
                    }
                    iter += 2;
                    continue;
                }
                // RFC 3986 reg-name: unreserved / pct-encoded / sub-delims. Not
                // '@', not a space, not a control character -- and the point of
                // spelling the set out is that everything absent from it is
                // refused rather than tolerated.
                // RFC 3986 reg-name minus the comma. The comma is a sub-delim and
                // so legal in a generic reg-name, but no host has one -- and it is
                // exactly what a REPEATED field turns into over HTTP/2, where
                // Http2 combines repeats on "," as RFC 9110 says a repeated field
                // line means. A client sending "host: a" twice therefore arrived
                // as the single value "a,a", which this accepted and dispatched,
                // while the HTTP/1 parser answers 400 for a duplicate Host. One
                // character, and the two protocols agree again.
                boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                        || (c >= '0' && c <= '9')
                        || c == '-' || c == '.' || c == '_' || c == '~'
                        || c == '!' || c == '$' || c == '&' || c == '\''
                        || c == '(' || c == ')' || c == '*' || c == '+'
                        || c == ';' || c == '=';
                if (!ok) {
                    return false;
                }
            }
        }
        if (hostEnd == value.length()) {
            return true;
        }
        if (value.charAt(hostEnd) != ':') {
            return false;
        }
        int digits = value.length() - hostEnd - 1;
        if (digits < 1 || digits > 5) {
            return false;
        }
        int port = 0;
        for (int iter = hostEnd + 1 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            if (c < '0' || c > '9') {
                return false;
            }
            port = port * 10 + (c - '0');
        }
        return port >= 1 && port <= 65535;
    }

    /// Whether this is one of the methods this server routes. Anything else is
    /// 501, not a 404 -- the path may well exist, the verb is what is unknown.
    ///
    /// Derived from KNOWN_METHODS rather than spelling the seven out again. The
    /// version this replaced did spell them out, and had no callers at all, so a
    /// method added to KNOWN_METHODS would have been routed by the HTTP/1 parser
    /// and refused here with nothing to notice the disagreement.
    private static boolean isKnownMethod(String method) {
        for (String known : KNOWN_METHODS) {
            if (known.equals(method)) {
                return true;
            }
        }
        return false;
    }

    /// The same token rule as isHeaderName, over a slice of the read buffer.
    private static boolean isRequestHeaderName(byte[] raw, int from, int to) {
        if (to <= from) {
            return false;
        }
        for (int iter = from ; iter < to ; iter++) {
            int c = raw[iter] & 0xff;
            boolean tchar = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '!' || c == '#' || c == '$' || c == '%' || c == '&'
                    || c == '\'' || c == '*' || c == '+' || c == '-' || c == '.'
                    || c == '^' || c == '_' || c == '`' || c == '|' || c == '~';
            if (!tchar) {
                return false;
            }
        }
        return true;
    }

    /// Whether this slice holds a byte no field value may carry. HTAB is allowed
    /// because RFC 9110 permits it inside a value; everything else below 0x20, and
    /// DEL, is a delimiter to somebody.
    private static boolean hasControlByte(byte[] raw, int from, int to) {
        for (int iter = from ; iter < to ; iter++) {
            int c = raw[iter] & 0xff;
            if ((c < 0x20 && c != '\t') || c == 0x7f) {
                return true;
            }
        }
        return false;
    }

    /// The same characters would break the log line they are reported on.
    private static String sanitizeForLog(String value) {
        StringBuilder out = new StringBuilder(value.length());
        for (int iter = 0 ; iter < value.length() ; iter++) {
            char c = value.charAt(iter);
            out.append(c == '\r' || c == '\n' || c < 0x20 ? '?' : c);
        }
        return out.toString();
    }

    /// HTTP/1.1 keeps the connection alive unless asked not to; HTTP/1.0 closes
    /// unless asked to keep it. Treating a 1.0 client as keep-alive leaves it
    /// waiting for a close that never comes.
    private static boolean wantsKeepAlive(Request request) {
        // headerContains rather than getHeader, and this is the hot path.
        //
        // getHeader materialises the value: asciiString allocates a char[] AND a
        // String, and .toLowerCase() allocates a second String -- four objects per
        // request to answer a question about a fixed token. The request already
        // holds its headers as positions into the read buffer, and
        // sliceContainsIgnoreCase answers straight off those bytes, so this is the
        // one call site that was throwing that away. Measured at 662 bytes
        // allocated per /plaintext request against a 4MB trigger, which is 60-90
        // collections a second, and the collector is what costs the tail.
        //
        // Same answers as before on both branches: headerContains is false when
        // the header is absent, so 1.0 still needs an explicit keep-alive and 1.1
        // still defaults to keeping the connection.
        if ("HTTP/1.0".equals(request.getVersion())) {
            return request.headerContains("connection", "keep-alive");
        }
        return !request.headerContains("connection", "close");
    }

    /// Answers a handshake its guard refused with the response the guard made:
    /// an ordinary HTTP response, headers and body, on a connection that then
    /// closes. Nothing of the upgrade has happened yet -- no 101 was sent, the
    /// descriptor is still an HTTP connection's -- so the client reads a
    /// complete answer and an end of stream, never half a socket.
    private void writeRefusedUpgrade(Conn conn, int fd, long session, Response refused) {
        int status = refused.status;
        if (status < 300 || refused.fileFd >= 0) {
            // Not a refusal anybody can act on: a guard that answered 200, or
            // with a file. The handshake is refused all the same.
            refused.discard();
            writeStatusOnly(conn, 403, null);
            return;
        }
        try {
            if (refused.hasDeferredJson) {
                conn.bodySink().reset();
                refused.writeDeferredJson(conn.bodySink());
            }
            writeResponse(conn, fd, session, refused, false, false, true);
            conn.writtenStatus = status;
            answeredEarly.add(Integer.valueOf(fd));
        } catch (IOException err) {
            // The peer is already gone; there is nowhere to report this.
        } catch (RuntimeException err) {
            System.err.println("a refused websocket handshake could not be answered: " + err);
        }
    }

    private void writeStatusOnly(Conn conn, int status, String message) {
        try {
            byte[] body = (message == null ? reason(status) : message)
                    .getBytes("UTF-8");
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n");
            head.append("Content-Type: text/plain; charset=utf-8\r\n");
            head.append("Date: ").append(currentHttpDate()).append("\r\n");
            head.append("Content-Length: ").append(body.length).append("\r\n");
            head.append("Connection: close\r\n\r\n");
            // ONE write, as writeUpgradeRequired does. Written as head then body, a
            // client that read the status line and closed -- leaving the rest
            // unread, which makes the close a reset -- failed the second write,
            // so writtenStatus was never set and the span of a 404 the client HAD
            // received reported no status at all. Seen on a slow CI runner.
            byte[] headBytes = head.toString().getBytes("UTF-8");
            byte[] whole = new byte[headBytes.length + body.length];
            System.arraycopy(headBytes, 0, whole, 0, headBytes.length);
            System.arraycopy(body, 0, whole, headBytes.length, body.length);
            conn.write(whole);
            conn.writtenStatus = status;
            answeredEarly.add(Integer.valueOf(conn.fd));
        } catch (IOException err) {
            // The peer is already gone; there is nowhere to report this.
        }
    }

    /// The methods this server routes. Anything else is 501, not a 404.
    ///
    /// Held as constants so a parsed method can BE one of them rather than a fresh
    /// String per request.
    private static final String[] KNOWN_METHODS = {
        "GET", "POST", "HEAD", "PUT", "DELETE", "PATCH", "OPTIONS"
    };

    /// The same constants as bytes, because comparing against the String walks it a
    /// character at a time and String.charAt is a call.
    ///
    /// Every one of these is matched against raw buffer bytes on the request path,
    /// and the comparison was reaching into a String for each character: a profile
    /// of the plaintext benchmark put String.charInternal at 4.92% of in-binary self
    /// time, third behind syscall dispatch and serveOne itself. A request line costs
    /// about eleven of those calls -- eight for the version and three for the method
    /// -- before a single header is looked at. Held as bytes the same comparison is
    /// a byte load, and the constants are built once at class initialisation.
    ///
    /// The IGNORE-CASE constants are stored already folded, so only the data side is
    /// folded at comparison time rather than both sides on every character.
    private static final byte[] HTTP_1_1_BYTES = asciiConstant("HTTP/1.1");
    private static final byte[] HTTP_1_0_BYTES = asciiConstant("HTTP/1.0");
    private static final byte[] CONTENT_LENGTH_BYTES = asciiConstant("content-length");
    private static final byte[] TRANSFER_ENCODING_BYTES = asciiConstant("transfer-encoding");
    private static final byte[] HOST_BYTES = asciiConstant("host");
    private static final byte[][] KNOWN_METHOD_BYTES = asciiConstants(KNOWN_METHODS);

    private static byte[] asciiConstant(String ascii) {
        byte[] out = new byte[ascii.length()];
        for (int iter = 0 ; iter < ascii.length() ; iter++) {
            out[iter] = (byte) ascii.charAt(iter);
        }
        return out;
    }

    private static byte[][] asciiConstants(String[] values) {
        byte[][] out = new byte[values.length][];
        for (int iter = 0 ; iter < values.length ; iter++) {
            out[iter] = asciiConstant(values[iter]);
        }
        return out;
    }

    /// A DECLARED path -- a mount prefix, a route pattern -- in the form a request
    /// for it arrives as.
    ///
    /// A target is canonicalised before anything compares it, so /assets%7E and
    /// /assets~ are one resource by then. Whatever the declaring side wrote has to
    /// speak the same form or it matches NEITHER spelling: not the encoded
    /// request, which no longer looks like that when it is compared, and not the
    /// decoded one, which never did. A mount configured that way is simply
    /// unreachable, with nothing at startup or request time to say so.
    ///
    /// Shares Request's rule rather than restating it, because two implementations
    /// of "which octets are unreserved" that drift apart is the same defect in a
    /// slower form.
    private static final char[] HEX = {'0', '1', '2', '3', '4', '5', '6', '7',
            '8', '9', 'A', 'B', 'C', 'D', 'E', 'F'};

    static String canonicalDeclaredPath(String value) {
        if (value == null || value.indexOf('%') < 0) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.length());
        int at = 0;
        while (at < value.length()) {
            char c = value.charAt(at);
            if (c == '%' && at + 2 < value.length()) {
                int hi = Request.hexDigit(value.charAt(at + 1));
                int lo = Request.hexDigit(value.charAt(at + 2));
                if (hi >= 0 && lo >= 0) {
                    if (Request.isUnreservedByte((hi << 4) | lo)) {
                        out.append((char) ((hi << 4) | lo));
                    } else {
                        // The same one spelling the request side settles on.
                        out.append('%').append(HEX[hi]).append(HEX[lo]);
                    }
                    at += 3;
                    continue;
                }
            }
            out.append(c);
            at++;
        }
        return out.toString();
    }

    /// Reads one request. Null when the peer closed; ProtocolException when what
    /// arrived is not a request this server will act on.
    private Request readRequest(Conn conn) throws IOException {
        // Cleared before the header block is read and raised once it has been
        // parsed, so fill() can tell "start of a request" from "midway through
        // one" -- which an empty buffer alone cannot say.
        conn.parsedFromBuffer = false;
        int headerEnd = indexOfHeaderEnd(conn.buffer, conn.pos);
        // An ABSOLUTE bound on the head, not a per-read one. SO_RCVTIMEO restarts
        // on every successful read, so a client sending one byte just inside each
        // window holds its worker for as long as it likes -- and in pool mode,
        // which is what TLS falls back to, the default sixteen such connections
        // are the whole server. Armed by the first byte rather than on entry: a
        // kept-alive connection may legitimately sit idle between requests, and
        // that idleness is the socket timeout's business, not this one.
        //
        // The head only. A body is bounded by MAX_BODY_BYTES and by the socket
        // timeout between reads, and a wall-clock bound on it would refuse a
        // large upload over a slow link, which is a real client rather than an
        // attack.
        // Carried across a park, so parking and resuming cannot extend it -- by
        // EVERY park: kept on the Conn from the moment it is armed until the head
        // is complete, since a TLS read that finds half a record parks from
        // inside fill() (Tls.readNow), not only from the probe below.
        long headDeadline = conn.headDeadline;
        while (headerEnd < 0) {
            if (conn.available() > MAX_HEADER_BYTES) {
                conn.headDeadline = 0;
                throw new ProtocolException(431, "request head too large");
            }
            if (conn.available() > 0 && headDeadline == 0) {
                headDeadline = System.currentTimeMillis() + SOCKET_TIMEOUT_MILLIS;
                conn.headDeadline = headDeadline;
            }
            if (headDeadline != 0 && System.currentTimeMillis() > headDeadline) {
                conn.headDeadline = 0;
                throw new ProtocolException(408, "the request head did not arrive in time");
            }
            if (conn.parkable && !conn.hasReplayBytes() && Tls.pending(conn.session) == 0
                    && !ServerSocket.awaitReadable(conn.fd, PARK_PROBE_MILLIS)) {
                // Nothing more has arrived: wait in the reactor, not on a worker.
                conn.headDeadline = headDeadline;
                throw ParkConnection.INSTANCE;
            }
            if (!conn.fill()) {
                return null;
            }
            headerEnd = indexOfHeaderEnd(conn.buffer, conn.pos);
        }
        conn.headDeadline = 0;          // complete: the next request arms its own
        // Parsed IN PLACE, out of the array the kernel filled. Nothing here builds
        // a String for a name or a value: the header block used to become a
        // String, be split into lines, each line split again and each half
        // substring'd, lower-cased and trimmed -- about 2.6KB per request, and the
        // largest single source of allocation in this server. Names and tokens are
        // ASCII by definition, so a byte comparison with an ASCII fold is exact.
        // From here the slices below name positions in THIS array, so fill() must
        // preserve it rather than let go of the borrow.
        conn.parsedFromBuffer = true;
        byte[] raw = conn.buffer;
        int blockStart = conn.pos;
        int blockEnd = headerEnd;
        conn.headStart = blockStart;
        conn.pos = headerEnd + 4;

        int lineEnd = indexOfCrLfWithin(raw, blockStart, blockEnd);
        if (lineEnd < 0) {
            lineEnd = blockEnd;         // a single request line with no headers
        }
        if (lineEnd == blockStart) {
            throw new ProtocolException(400, "empty request");
        }

        int firstSpace = indexOfByte(raw, blockStart, lineEnd, (byte) ' ');
        int secondSpace = firstSpace < 0 ? -1
                : indexOfByte(raw, firstSpace + 1, lineEnd, (byte) ' ');
        if (firstSpace < 0 || secondSpace < 0
                || indexOfByte(raw, secondSpace + 1, lineEnd, (byte) ' ') >= 0) {
            throw new ProtocolException(400, "malformed request line");
        }

        String version;
        int versionStart = secondSpace + 1;
        int versionLength = lineEnd - versionStart;
        if (sliceEquals(raw, versionStart, versionLength, HTTP_1_1_BYTES)) {
            version = "HTTP/1.1";
        } else if (sliceEquals(raw, versionStart, versionLength, HTTP_1_0_BYTES)) {
            version = "HTTP/1.0";
        } else {
            throw new ProtocolException(505, "unsupported HTTP version");
        }

        String method = knownMethod(raw, blockStart, firstSpace - blockStart);
        if (method == null) {
            // 501, not 404: the path may well exist, the verb is what is unknown.
            throw new ProtocolException(501, "unsupported method");
        }

        int targetStart = firstSpace + 1;
        int targetLength = secondSpace - targetStart;
        // Valid hex that is NOT valid UTF-8, which is a different thing from a bad
        // escape and was the one still unchecked here. "?name=%C3%28" is a
        // truncated two-byte sequence, and new String(_, "UTF-8") answers U+FFFD
        // rather than failing -- so the handler received "\uFFFD(" and the request
        // became indistinguishable from "?name=%EF%BF%BD%28", which spells that
        // value legitimately. Two request spellings, one handler input, and a
        // frontend that validates UTF-8 rejects only one of them: the same
        // proxy-versus-origin disagreement as a malformed Host.
        //
        // Refused here rather than in queryParam, which returns a String and has
        // no way to say "malformed" -- answering null there would make a bad
        // parameter look absent, which is worse than either. The same decision
        // this PR already took for a request BODY and for a static file path; the
        // target was the remaining hole.
        //
        // Note this does not reject a malformed ESCAPE. percentDecode passes "%zz"
        // through as literal bytes, browsers do send a bare '%', and tightening
        // that is a separate question from whether what DID decode is text.
        // AND A RAW CONTROL BYTE, which this same call refuses first: NUL, TAB, a
        // bare LF and DEL are all rejected before any decoding, because every one
        // of them IS valid UTF-8 and a UTF-8 test alone would pass them straight
        // through to whatever routes on the target. The rule is inside
        // targetDecodesToUtf8 rather than beside it so that the h2 path, which
        // calls the String form of the same function, cannot be given one and not
        // the other -- a review has read the name here and concluded the check
        // was missing, so this says where it is. The message names both for the
        // same reason: a client that sent a TAB was being told its target was not
        // valid UTF-8, which is true of neither the byte nor the complaint.
        if (!targetDecodesToUtf8(raw, targetStart, targetStart + targetLength)) {
            throw new ProtocolException(400,
                    "the request target holds a control character or is not valid UTF-8");
        }
        if (targetHasFragment(raw, targetStart, targetStart + targetLength)) {
            throw new ProtocolException(400, "the request target carries a fragment");
        }
        // The origin-form target when it had to be built rather than pointed at.
        String synthesized = null;
        // The authority of an absolute-form target. RFC 9112 3.2.2 says a server
        // receiving one MUST use it and IGNORE the Host field, so keeping it lets
        // the two be compared: a proxy sending "GET http://public.example/p" with
        // "Host: internal.example" would otherwise leave getHeader("host") saying
        // internal.example to whatever routes or authorizes on it.
        String absoluteAuthority = null;
        // Absolute-form ("GET http://host/path"), which a request through a proxy
        // uses and RFC 9112 requires a server to accept.
        if (sliceStartsWithIgnoreCase(raw, targetStart, targetLength, "http://")
                || sliceStartsWithIgnoreCase(raw, targetStart, targetLength, "https://")) {
            int schemeEnd = indexOfByte(raw, targetStart, targetStart + targetLength, (byte) ':');
            int authority = schemeEnd + 3;      // past "://"
            int end = targetStart + targetLength;
            int slash = indexOfByte(raw, authority, end, (byte) '/');
            int question = indexOfByte(raw, authority, end, (byte) '?');
            // Whichever comes first ends the authority. Looking only for '/' drops the
            // query of "http://host?a=b" on the floor, and reads a '/' INSIDE a query
            // value as the start of the path.
            int authorityEnd = end;
            if (slash >= 0 && (question < 0 || slash < question)) {
                authorityEnd = slash;
            } else if (question >= 0) {
                authorityEnd = question;
            }
            absoluteAuthority = asciiString(raw, authority, authorityEnd - authority);
            if (slash >= 0 && (question < 0 || slash < question)) {
                targetLength = end - slash;
                targetStart = slash;
            } else if (question >= 0) {
                // No path but a query. The origin-form is "/" followed by that query,
                // which is not a range of this buffer, so it has to be built.
                synthesized = "/" + asciiString(raw, question, end - question);
                targetStart = -1;
            } else {
                targetStart = -1;               // origin-form is just "/"
            }
        }
        String target;
        if (targetStart < 0) {
            target = synthesized == null ? "/" : synthesized;
        } else {
            if (targetLength == 0
                    || (raw[targetStart] != '/'
                        && !(targetLength == 1 && raw[targetStart] == '*'
                             && "OPTIONS".equals(method)))) {
                throw new ProtocolException(400, "malformed request target");
            }
            target = conn.internTarget(raw, targetStart, targetLength);
        }
        // The slice a generated router matches on, so it compares the bytes the
        // parser already has instead of the String it just built. Zero when the
        // target had to be BUILT rather than pointed at -- absolute-form with no
        // path -- because then no range of this buffer holds it and the String is
        // the only representation. Passing 0,0 for every request, which is what
        // this did, left the byte path unreachable and every route matched as a
        // String: correct, and none of the point.
        int sliceStart = targetStart < 0 ? 0 : targetStart;
        int sliceLength = targetStart < 0 ? 0 : targetLength;

        // Four ints per header, into a buffer the connection reuses.
        int[] slices = conn.slices;
        int headerCount = 0;
        int at = lineEnd + 2;
        while (at < blockEnd) {
            int end = indexOfCrLfWithin(raw, at, blockEnd);
            if (end < 0) {
                end = blockEnd;
            }
            if (end == at) {
                at = end + 2;
                continue;
            }
            int first = raw[at] & 0xff;
            if (first == ' ' || first == '\t') {
                // Obsolete line folding. Two parsers disagreeing about where a
                // header ends is how a request is smuggled; RFC 9112 says reject.
                throw new ProtocolException(400, "obsolete line folding");
            }
            int colon = indexOfByte(raw, at, end, (byte) ':');
            if (colon <= at) {
                throw new ProtocolException(400, "malformed header");
            }
            int nameStart = at;
            int nameEnd = colon;
            // RFC 9112 5.1: no whitespace between the field name and the colon, and
            // a server MUST reject a message that has it. Trimming it instead made
            // "Content-Length : 5" a valid Content-Length here while an intermediary
            // in front either rejects that line or reads it as a different field.
            // Two parsers disagreeing about which headers a request carries is how a
            // request is smuggled, which is why the obsolete line folding above is
            // refused rather than joined up.
            if (nameEnd > nameStart && isSpace(raw[nameEnd - 1])) {
                throw new ProtocolException(400, "whitespace before header colon");
            }
            int valueStart = colon + 1;
            int valueEnd = end;
            while (valueStart < valueEnd && isSpace(raw[valueStart])) {
                valueStart++;
            }
            while (valueEnd > valueStart && isSpace(raw[valueEnd - 1])) {
                valueEnd--;
            }
            if (headerCount * 4 + 4 > slices.length) {
                int[] grown = new int[slices.length * 2];
                System.arraycopy(slices, 0, grown, 0, slices.length);
                slices = grown;
                conn.slices = grown;
            }
            // The name must be a TOKEN and the value must carry no control
            // character. Both are smuggling defences, the same one the folding
            // and whitespace-before-colon rules above are: this parser finds the
            // end of a field by scanning for CRLF, so a bare LF inside a value is
            // just a byte to it -- while an intermediary that accepts bare LF as
            // a delimiter reads "X: v\nContent-Length: 5" as TWO fields and frames
            // the body by that length. One connection, two readings, and the next
            // request on it is whatever the attacker put after the body. The
            // response side already refuses exactly this shape (isHeaderName); a
            // request is the direction that matters more.
            if (!isRequestHeaderName(raw, nameStart, nameEnd)) {
                throw new ProtocolException(400, "malformed header name");
            }
            if (hasControlByte(raw, valueStart, valueEnd)) {
                throw new ProtocolException(400, "control character in a header value");
            }
            int base = headerCount * 4;
            slices[base] = nameStart;
            slices[base + 1] = nameEnd - nameStart;
            slices[base + 2] = valueStart;
            slices[base + 3] = valueEnd - valueStart;
            headerCount++;
            at = end + 2;
        }

        Request request;
        if (POOL_REQUEST) {
            if (conn.pooledRequest == null) {
                conn.pooledRequest = new Request(method, target, version, raw, slices,
                                                 headerCount, null, sliceStart, sliceLength);
            } else {
                conn.pooledRequest.reset(conn, method, target, version, raw, slices, headerCount,
                        null, sliceStart, sliceLength);
            }
            request = conn.pooledRequest;
        } else {
            request = new Request(method, target, version, raw, slices, headerCount, null,
                    sliceStart, sliceLength);
        }
        // The connection has to be able to find whichever of the two it is: a
        // borrow that becomes private has to take the request's pointer with it,
        // and without pooling there is no other reference to follow. Never
        // cleared, because the re-point compares the array identity and a request
        // that has moved on names a different one.
        conn.liveRequest = request;

        int contentLengthAt = -1;
        boolean chunked = false;
        String transferEncoding = null;
        // Only allocated for a SECOND Transfer-Encoding field. Joining with + in
        // the loop was quadratic in how many a client chose to send, and the one
        // field every real request carries should not pay for that case.
        StringBuilder joinedEncodings = null;
        int hostCount = 0;
        String hostValue = null;
        for (int iter = 0 ; iter < headerCount ; iter++) {
            int base = iter * 4;
            if (sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], CONTENT_LENGTH_BYTES)) {
                // Two different lengths means two readings of where this request
                // ends. Refuse rather than pick one.
                if (contentLengthAt >= 0
                        && !slicesEqual(raw, slices[contentLengthAt + 2], slices[contentLengthAt + 3],
                                        slices[base + 2], slices[base + 3])) {
                    throw new ProtocolException(400, "conflicting Content-Length");
                }
                contentLengthAt = base;
            } else if (sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1],
                                            TRANSFER_ENCODING_BYTES)) {
                // Every instance, in order, joined with commas. RFC 9110 5.3 makes
                // repeated fields mean the same as one field holding the joined
                // list, and framing has to be decided on the whole list: assigning
                // per field let a second Transfer-Encoding overwrite the first, so
                // "chunked" followed by anything else fell back to Content-Length
                // here while a proxy in front still framed it as chunked.
                String value = asciiString(raw, slices[base + 2], slices[base + 3]);
                if (transferEncoding == null) {
                    transferEncoding = value;
                } else {
                    if (joinedEncodings == null) {
                        joinedEncodings = new StringBuilder(transferEncoding);
                    }
                    joinedEncodings.append(',').append(value);
                }
            } else if (sliceEqualsIgnoreCase(raw, slices[base], slices[base + 1], HOST_BYTES)) {
                hostCount++;
                if (hostValue == null) {
                    hostValue = conn.internHost(raw, slices[base + 2], slices[base + 3]);
                }
            }
        }
        if (joinedEncodings != null) {
            transferEncoding = joinedEncodings.toString();
        }
        if (transferEncoding != null) {
            // RFC 9112 6.1: chunked MUST be the final coding, and a server that
            // cannot decode the rest MUST NOT guess at the framing. An unsupported
            // coding, chunked twice, or chunked in the middle all mean this server
            // and the next hop could choose different message boundaries.
            chunked = requireChunkedIsFinalCoding(transferEncoding);
        }
        // RFC 9112: an HTTP/1.1 request MUST carry Host, and a server MUST reject
        // one that does not. Routing on a name the client never sent is how a
        // request reaches the wrong virtual host.
        if ("HTTP/1.1".equals(version) && hostCount == 0) {
            throw new ProtocolException(400, "missing Host header");
        }
        // Refused rather than silently preferred one of the two. The authority is
        // what this server must act on, but a handler reading getHeader("host")
        // would still see the other, and a request that carries two different
        // answers to "which host did you mean" has no honest interpretation.
        if (absoluteAuthority != null && hostValue != null
                && !absoluteAuthority.equalsIgnoreCase(hostValue)) {
            throw new ProtocolException(400,
                    "the request target's authority and the Host header disagree");
        }
        // RFC 9112 3.2: more than one Host is a 400. Accepting it lets the two
        // request APIs disagree -- getHeader returns the first, getHeaders keeps the
        // last -- so a handler and whatever authorized it can read different
        // authorities out of the same request.
        if (hostCount > 1) {
            throw new ProtocolException(400, "duplicate Host header");
        }
        // And the authority has to BE one. Everything above settles which answer
        // to "which host did you mean" the request carries; none of it looks at
        // whether the answer is well formed, so "Host: user@internal" and
        // "Host: example.com:not-a-port" reached the handler intact. An
        // application routing or authorizing on getHeader("host") then acts on a
        // value a conforming parser in front of it would have rejected, and the
        // proxy and the origin disagreeing about the authority is the same class
        // of defect as the two framings below -- it is just spelled with a Host
        // instead of a Content-Length.
        //
        // The absolute-form authority is checked as well rather than relying on
        // the equality test above to carry the verdict across: that test runs only
        // when BOTH are present, and an HTTP/1.0 absolute-form request has no Host
        // to compare against.
        if (hostValue != null && !isAuthority(hostValue)) {
            throw new ProtocolException(400, "the Host header is not a valid authority");
        }
        if (absoluteAuthority != null && !isAuthority(absoluteAuthority)) {
            throw new ProtocolException(400,
                    "the request target's authority is not a valid authority");
        }

        String contentLength = contentLengthAt < 0 ? null : "set";
        int declaredLength = contentLengthAt < 0 ? -1
                : sliceToInt(raw, slices[contentLengthAt + 2], slices[contentLengthAt + 3]);

        if (chunked && contentLength != null) {
            // Both framings in one request is precisely how a request is smuggled
            // past a proxy that believes one and a server that believes the other.
            throw new ProtocolException(400, "both Content-Length and Transfer-Encoding");
        }
        boolean spoolable = (chunked || contentLength != null)
                && isSpoolable(request.getHeader("Content-Type"),
                        request.getHeader("Content-Encoding"));

        // BEFORE THE EXPECTATION IS ANSWERED, because 100 Continue is an
        // invitation to send a body and these are the two reasons this server
        // already knows it will not take one. Answering "go ahead" and then 413
        // is the exact cost the mechanism exists to avoid: a conforming client
        // uploads everything it declared -- up to the limit it is about to be
        // refused for -- before it learns the answer. RFC 9110 10.1.1 says to
        // send the final status instead when the request would be rejected.
        //
        // The body read below relies on these having run; they used to sit there
        // instead, which is why a request with no Expect behaved correctly and
        // one that politely asked first did not.
        // The route's own limit, from the head, so a body past it is refused
        // before a byte of it is read -- what Spring's readNBytes(LIMIT + 1)
        // bounded. Only when there is a body to bound.
        if ((chunked || contentLength != null) && handler instanceof BodyLimits) {
            request.bodyLimit = ((BodyLimits) handler).bodyLimit(request);
        }
        if (contentLength != null) {
            // sliceToInt returns -1 for anything that is not a plain non-negative
            // decimal, which covers the malformed and the negative cases the two
            // separate checks here used to make after parsing.
            if (declaredLength < 0) {
                throw new ProtocolException(400, "malformed Content-Length");
            }
            if (declaredLength > bodyCap(request,
                    spoolable ? MAX_SPOOLED_BODY_BYTES : MAX_BODY_BYTES)) {
                throw new ProtocolException(413, "request body too large");
            }
        }

        String expectation = request.getHeader("Expect");
        if (expectation != null) {
            // EVERY token, not just whether the one we know is among them. An
            // earlier version asked headerContains for 100-continue and answered
            // it, so "Expect: 100-continue, custom-extension" got its interim
            // response and the extension nobody can satisfy was ignored -- leniency
            // chosen on purpose and wrong, because the field is a list of things
            // the client expects to hold and this server cannot make one of them
            // true.
            //
            // An expectation this server does not know is answered NOW rather than
            // ignored, whichever way it arrives. The mechanism exists so the client
            // waits to be told before sending, so ignoring the field and dropping
            // into the body read leaves both sides waiting for each other until the
            // receive deadline -- the client for a reply it was invited to expect,
            // the server for a body that is not coming. 417 is what RFC 9110
            // provides, and it costs one round trip instead of a timeout.
            if (!onlyExpects100Continue(expectation)) {
                throw new ProtocolException(417, "unsupported expectation");
            }
            // The client is entitled to this before sending the body. A server
            // that stays silent makes every such client pay its whole timeout
            // first.
            if (conn.continueSent) {
                conn.continueSent = false;  // sent before the body was collected
            } else {
                conn.write(CONTINUE_100);
            }
        }

        if (conn.parkable && conn.replay == null
                && (chunked || (contentLength != null && declaredLength > conn.available()))) {
            // Pool mode: the body is gathered in the reactor (collectBody) and this
            // head parsed again over head+body once it is all here, so a slow
            // upload never holds a worker between its packets.
            conn.collector = new BodyCollector(chunked, declaredLength,
                    bodyCap(request, spoolable ? MAX_SPOOLED_BODY_BYTES : MAX_BODY_BYTES),
                    expectation != null);
            conn.collector.start(conn);
            throw ParkConnection.INSTANCE;
        }
        String body = null;
        byte[] binary = null;
        if (spoolable && (chunked || declaredLength > SPOOL_THRESHOLD)) {
            // Written to the spool as it arrives, so the heap holds one read's
            // worth whatever the client declared. Closed here on every way out
            // but success; on success the Request owns it and the serving loop
            // closes it when the exchange ends.
            Spool spool = new Spool(SPOOL_THRESHOLD, bodyCap(request, MAX_SPOOLED_BODY_BYTES),
                    SPOOL_DIRECTORY);
            boolean kept = false;
            try {
                boolean complete = chunked
                        ? readChunked(conn, spool, bodyCap(request, MAX_SPOOLED_BODY_BYTES)) != null
                        : conn.spoolTo(spool, declaredLength);
                if (!complete) {
                    return null;
                }
                if (spool.length() == 0) {
                    return request;
                }
                request.setBody(spool);
                kept = true;
                return request;
            } finally {
                if (!kept) {
                    spool.close();
                }
            }
        }
        if (chunked) {
            byte[] decoded = readChunked(conn, null, bodyCap(request, MAX_BODY_BYTES));
            if (decoded == null) {
                return null;
            }
            if (decoded.length > 0) {
                Object[] content = bodyContent(request, decoded, 0, decoded.length);
                body = (String) content[0];
                binary = (byte[]) content[1];
            }
        } else if (contentLength != null) {
            // Already refused above if it was malformed or too large, which has to
            // happen before an Expect is answered rather than here.
            if (!conn.fillTo(declaredLength)) {
                return null;
            }
            if (declaredLength > 0) {
                Object[] content = bodyContent(request, conn.buffer, conn.pos, declaredLength,
                        conn.bodyScratch);
                body = (String) content[0];
                binary = (byte[]) content[1];
                // The next request on this connection may take this one's array.
                // Requests on an HTTP/1.1 connection are read one after another,
                // and getBodyBytes() lends the array for the length of the handler
                // only, so by then nothing may hold it. Taken only when the lengths
                // are equal, because the array's length IS the body's length to
                // every reader. A client that posts records of one size -- the
                // steady case for a JSON API -- then allocates no body at all, and
                // at 2.5KB that body was the request's one allocation too large for
                // a heap page: a malloc, a row in the collector's table and a free.
                //
                // Nothing may hold it ONLY when the handler was never given it:
                // Request.getBodyBytes() clears this field, so an array a handler
                // received (a byte[] body parameter, a webhook that queues the
                // payload) is never written again. What is left is a body the
                // generated router's codec parsed through borrowBodyBytes(), or one
                // nothing read.
                Request scratchOwner = conn.bodyScratchOwner;
                if (binary != null && binary == conn.bodyScratch && scratchOwner != null //NOPMD CompareObjectsWithEquals - the body was copied into the lent array
                        && scratchOwner != request) { //NOPMD CompareObjectsWithEquals - a different request object
                    scratchOwner.bodyArrayTaken();
                }
                conn.bodyScratch = binary != null && binary.length <= BODY_SCRATCH_MAX
                        ? binary : null;
                conn.bodyScratchOwner = conn.bodyScratch != null ? request : null;
                request.bodyOwner = conn;
                conn.pos += declaredLength;
            }
        }
        // The body is the only field not known when the header block was parsed.
        // Both branches below run during PARSING -- before this Request is handed
        // to a handler -- so neither one mutates anything a handler can see, and
        // "immutable to its handler" is preserved either way. The slices and the
        // array are shared, not copied.
        if (body == null && binary == null) {
            return request;
        }
        // THE BODY ONLY. This used to re-point the whole request -- every field
        // again, out of the locals above -- and `raw` is the one that cannot be
        // re-pointed from here: reading the body may have taken the buffer
        // private, and the local still names the HOST's shared array. Putting it
        // back handed the request whatever had been read into that array since,
        // which for a body arriving in a later packet is the next connection's
        // request: headerCount and slices stayed this request's while the bytes
        // under them became another client's.
        //
        // Reproduced with two connections on one host -- a POST whose head and
        // body arrive separately, one GET served in between -- where every
        // getHeader answered null against a request whose own head was still
        // perfectly intact 82 bytes away. Nothing else changed between the parse
        // and here, so nothing else needs assigning.
        request.setBody(body, binary);
        return request;
    }

    /// What a request body becomes for its handler: `{text, null}` or
    /// `{null, bytes}`.
    ///
    /// A `Content-Encoding: gzip` body is inflated first, to at most
    /// MAX_BODY_BYTES -- the limit a plain body has, so compression cannot carry
    /// a larger one past it. Any other coding is a 415: decoding it is the
    /// server's job, and handing a handler bytes it cannot read is not.
    ///
    /// Then the Content-Type decides. A text body -- `text/*`, JSON, XML, a
    /// urlencoded form, or no type at all -- is checked to be UTF-8 before it is
    /// decoded: new String replaces a malformed sequence with U+FFFD rather than
    /// failing, so without the check the handler is handed text the client never
    /// sent, and whatever validated it validated the replacement. Anything else
    /// is binary -- an image, `application/octet-stream`, a
    /// `multipart/form-data` upload -- and is kept as bytes, unchecked, for
    /// getBodyBytes(). Note the query-string decoder does the same thing with
    /// percent-decoded bytes; that one is left alone deliberately, because
    /// refusing a query parameter is a different policy from refusing a body.
    ///
    /// Shared by HTTP/1.1 and HTTP/2, so both protocols give a handler the same
    /// body for the same request.
    static Object[] bodyContent(Request request, byte[] data, int offset, int length)
            throws ProtocolException {
        return bodyContent(request, data, offset, length, null);
    }

    /// The largest body array a connection keeps for its next request.
    private static final int BODY_SCRATCH_MAX = 64 * 1024;

    /// [#bodyContent(Request, byte[], int, int)] with an array the copy may be made
    /// into instead of a new one, when it is exactly the body's length: the array
    /// of the connection's previous request, which nothing may hold any more.
    static Object[] bodyContent(Request request, byte[] data, int offset, int length, byte[] spare)
            throws ProtocolException {
        // The listener refuses an oversized body from its Content-Length before
        // reading it; checked here as well so every other way in -- MockMvc's
        // in-process dispatch -- refuses what production refuses.
        if (length > MAX_BODY_BYTES) {
            throw new ProtocolException(413, "request body too large");
        }
        String coding = request.getHeader("Content-Encoding");
        if (coding != null) {
            coding = coding.trim();
            if ("gzip".equalsIgnoreCase(coding) || "x-gzip".equalsIgnoreCase(coding)) {
                data = gunzip(data, offset, length);
                offset = 0;
                length = data.length;
            } else if (coding.length() > 0 && !"identity".equalsIgnoreCase(coding)) {
                throw new ProtocolException(415, "unsupported Content-Encoding");
            }
        }
        if (spare != null && spare.length != length) {
            spare = null;
        }
        if (isBinaryType(request.getHeader("Content-Type"))) {
            // The spare can be the array the previous text body was validated in,
            // and the pooled Request still remembers it as text; this body is not.
            request.textBytes = null;
            byte[] copy = spare != null ? spare : new byte[length];
            System.arraycopy(data, offset, copy, 0, length);
            return new Object[] {null, copy};
        }
        if (!Utf8.isValid(data, offset, length)) {
            throw new ProtocolException(400, "the request body is not valid UTF-8");
        }
        // A text body is kept as its validated UTF-8 bytes and decoded only when a
        // handler asks for the String (Request.getBody decodes bodyBytes lazily).
        // Decoding here made a JSON POST pay for the body three times: the String,
        // then getBodyBytes re-encoding it for the generated codec's JsonStream --
        // and at 2.5KB each of those is past the 2KB BiBOP limit, so both were
        // malloc'd objects entered in the collector's heap index under its lock.
        byte[] copy = spare != null ? spare : new byte[length];
        System.arraycopy(data, offset, copy, 0, length);
        // Remembered by identity, so the request does not scan them again to answer
        // isBodyText() or getBody(); any other array put in their place is checked.
        request.textBytes = copy;
        return new Object[] {null, copy};
    }

    /// Whether a Content-Type names a body that is not text. Text is `text/*`,
    /// JSON and XML (with their `+json`/`+xml` suffixes), a urlencoded form,
    /// JavaScript and GraphQL; a missing type is text too, which is what every
    /// body was before binary ones were kept. Compared without case folding,
    /// since a media type is ASCII by specification and toLowerCase() is not.
    static boolean isBinaryType(String contentType) {
        if (contentType == null) {
            return false;
        }
        int semi = contentType.indexOf(';');
        String type = (semi < 0 ? contentType : contentType.substring(0, semi)).trim();
        if (type.length() == 0 || type.regionMatches(true, 0, "text/", 0, 5)) {
            return false;
        }
        if ("application/json".equalsIgnoreCase(type)
                || "application/xml".equalsIgnoreCase(type)
                || "application/x-www-form-urlencoded".equalsIgnoreCase(type)
                || "application/javascript".equalsIgnoreCase(type)
                || "application/graphql".equalsIgnoreCase(type)) {
            return false;
        }
        return !(endsWithIgnoreCase(type, "+json") || endsWithIgnoreCase(type, "+xml"));
    }

    private static boolean endsWithIgnoreCase(String value, String suffix) {
        return value.length() >= suffix.length()
                && value.regionMatches(true, value.length() - suffix.length(), suffix, 0,
                        suffix.length());
    }

    /// Inflates a gzip body, refusing one that grows past MAX_BODY_BYTES (413) or
    /// is not gzip at all (400).
    ///
    /// Every member is decoded: a gzip body may be several members back to back
    /// (RFC 1952 2.2), and stopping at the end of the first handed the handler a
    /// silently truncated payload. Bytes after a member that are not another
    /// member are refused rather than ignored.
    static byte[] gunzip(byte[] data, int offset, int length) throws ProtocolException {
        ByteSink out = new ByteSink(Math.max(256, Math.min(length * 4, MAX_BODY_BYTES)));
        byte[] chunk = new byte[8192];
        int pos = offset;
        int end = offset + length;
        do {
            java.io.ByteArrayInputStream source = new java.io.ByteArrayInputStream(data, pos, end - pos);
            com.codename1.io.gzip.GZIPInputStream in = null;
            int unread;
            try {
                in = new com.codename1.io.gzip.GZIPInputStream(source);
                while (true) {
                    int n = in.read(chunk, 0, chunk.length);
                    if (n < 0) {
                        break;
                    }
                    if (out.length() + n > MAX_BODY_BYTES) {
                        throw new ProtocolException(413, "request body too large once decompressed");
                    }
                    out.put(chunk, 0, n);
                }
                // What this member did not use: still in the source, or read
                // ahead into the inflater and left over at the member's end.
                byte[] left = in.getAvailIn();
                unread = source.available() + (left == null ? 0 : left.length);
            } catch (ProtocolException err) {
                throw err;
            } catch (IOException err) {
                throw new ProtocolException(400, "the request body is not valid gzip", err);
            } finally {
                if (in != null) {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // In memory; nothing to release.
                    }
                }
            }
            int next = end - unread;
            if (next <= pos) {
                throw new ProtocolException(400, "the request body is not valid gzip");
            }
            pos = next;
        } while (pos < end);
        return usedBytes(out);
    }

    /// Decodes a chunked body: a size in hex, CRLF, that many bytes, CRLF, until a
    /// zero-length chunk. The trailer section after it is consumed and discarded --
    /// ignoring trailers is allowed, but leaving them in the stream would
    /// desynchronise the next request on a keep-alive connection.
    /// With a `spool`, the decoded body is written to it chunk by chunk -- each
    /// chunk as it arrives, never a whole chunk in the connection buffer -- and
    /// under MAX_SPOOLED_BODY_BYTES; the answer is then an empty array, or null
    /// for a peer that went away.
    private byte[] readChunked(Conn conn, Spool spool, long cap) throws IOException {
        // Charged against the SAME process-wide budget the fixed-length path uses.
        // Bounding only that path left this one open: a chunked body is capped per
        // request at MAX_BODY_BYTES and by nothing at all across requests, so
        // enough unauthenticated clients sending almost 8 MiB each and pausing
        // before the terminating chunk retain gigabytes until their rate deadlines
        // expire, with CN1_HTTP_MAX_UPLOAD_MB looking on.
        //
        // The figure charged is what this read is RETAINING: the chunks already
        // accumulated plus what is buffered on the connection for the chunk in
        // progress. Charging only the first would miss the second, which grows to
        // a whole chunk -- the same "fixed one of the two" that made this comment
        // necessary in the first place.
        long[] charged = { 0 };
        try {
            // A ByteSink rather than a ByteArrayOutputStream, because the reservation
            // below has to follow the ALLOCATION and a stream does not say how big its
            // array is. Both double when they grow, so charging the logical body left
            // roughly half of a grown buffer uncounted: a client crossing a growth
            // boundary and then pausing held about 8MB against a 4MB charge, and enough
            // connections doing it hold close to twice CN1_HTTP_MAX_UPLOAD_MB while the
            // guard believes it is inside the limit. bytes().length is the capacity, so
            // it can be charged for what it really is.
            ByteSink body = new ByteSink(1024);
            // The same floor rate the fixed-length path got, over the WHOLE chunked
            // read: the size lines, the data and the trailers. Each of the three fill
            // loops below restarts the socket timeout on every successful read, so a
            // client sending a one-byte chunk just inside each window could hold a
            // worker for years before the 8 MiB cap ever came into view -- and in pool
            // mode, which is what TLS uses, enough of those are the server. Bounding
            // only the fixed-length path left this one open.
            long started = System.currentTimeMillis();
            while (true) {
                int lineEnd = indexOfCrLf(conn.buffer, conn.pos);
                while (lineEnd < 0) {
                    // A chunk-size line with no CRLF would otherwise be read for ever:
                    // fill() reallocates and copies what is already buffered, and none
                    // of it counts toward MAX_BODY_BYTES because no body byte has been
                    // framed yet. Metadata gets the same ceiling the header block has.
                    if (conn.available() > MAX_HEADER_BYTES) {
                        throw new ProtocolException(400, "chunk size line too long");
                    }
                    requireChunkedProgress(started, body.length() + conn.available());
                    reserveUploadUpTo(charged, body.length() + conn.available());
                    if (!conn.fill()) {
                        return null;
                    }
                    lineEnd = indexOfCrLf(conn.buffer, conn.pos);
                }
                // NO CONTROL BYTE ANYWHERE ON THE LINE, checked before any of it is
                // discarded. The extension after ';' is thrown away unread, so a bare
                // LF inside one was swallowed with it -- this parser scans on to the
                // next CRLF, while an intermediary that ends a chunk line at LF stops
                // there and reads the rest as chunk data or as the next request. That
                // is the same disagreement the trailer loop below refuses, and the
                // comment under this one already claims this line refuses it too.
                if (hasControlByte(conn.buffer, conn.pos, lineEnd)) {
                    throw new ProtocolException(400, "control character in a chunk size line");
                }
                String sizeLine = new String(conn.buffer, conn.pos, lineEnd - conn.pos, "UTF-8");
                // A chunk-size may carry extensions after a ';'; the size is before it.
                int semi = sizeLine.indexOf(';');
                if (semi >= 0) {
                    sizeLine = sizeLine.substring(0, semi);
                }
                // 1*HEXDIG, on the raw text. Integer.parseInt(_, 16) took a sign and
                // any Unicode digit, so "+1" and U+0661 both framed a one-byte chunk
                // and "-0" framed the TERMINATING one -- while the intermediary in
                // front rejects all three. A server that frames a message differently
                // from the proxy ahead of it is the whole of request smuggling, and
                // this parser refuses bare LF and obsolete folding for exactly that
                // reason. No trim either: HTTP does not allow space around the size.
                int size = Hex.parse(sizeLine, 0, sizeLine.length());
                if (size < 0) {
                    throw new ProtocolException(400, "malformed chunk size");
                }
                conn.pos = lineEnd + 2;
                if (size == 0) {
                    // Trailers, terminated by a bare CRLF. Bounded in total, not per
                    // line: an endless run of short well-formed trailers costs exactly
                    // as much memory as one endless line.
                    int trailerBytes = 0;
                    while (true) {
                        int trailerEnd = indexOfCrLf(conn.buffer, conn.pos);
                        while (trailerEnd < 0) {
                            if (conn.available() > MAX_HEADER_BYTES) {
                                throw new ProtocolException(400, "chunk trailer too long");
                            }
                            requireChunkedProgress(started, body.length() + conn.available());
                            reserveUploadUpTo(charged, body.length() + conn.available());
                            if (!conn.fill()) {
                                // EOF before the blank line that ends the trailers: the
                                // chunked framing never finished, so this is a truncated
                                // message, not a complete one. Returning the body here
                                // ran the handler on it -- and for a mutating request
                                // that means committing half a message. The fixed-length
                                // and chunk-data paths both return null; so does this.
                                return null;
                            }
                            trailerEnd = indexOfCrLf(conn.buffer, conn.pos);
                        }
                        trailerBytes += (trailerEnd - conn.pos) + 2;
                        if (trailerBytes > MAX_HEADER_BYTES) {
                            throw new ProtocolException(400, "chunk trailers too large");
                        }
                        boolean blank = trailerEnd == conn.pos;
                        if (!blank) {
                            // THE SAME CHECKS THE HEADER BLOCK GETS, and for the same
                            // reason. This loop finds the end of a trailer by scanning
                            // for CRLF, so a bare LF inside one was just a byte to it:
                            // a zero chunk followed by "X: v\n\nGET /next ..." ended
                            // the trailer section at an intermediary that treats LF as
                            // a delimiter, while this consumed the whole thing --
                            // including the next request -- as opaque trailer text. The
                            // two then disagree about where the next request starts on
                            // a reused connection, which is the whole of smuggling. The
                            // header block above refuses exactly this shape; a trailer
                            // is a header field and gets the same treatment.
                            int colon = -1;
                            for (int scan = conn.pos ; scan < trailerEnd ; scan++) {
                                if (conn.buffer[scan] == ':') {
                                    colon = scan;
                                    break;
                                }
                            }
                            // No colon covers obsolete folding too: a continuation line
                            // begins with space and carries none.
                            if (colon < 0 || !isRequestHeaderName(conn.buffer, conn.pos, colon)) {
                                throw new ProtocolException(400, "malformed trailer name");
                            }
                            int valueStart = colon + 1;
                            while (valueStart < trailerEnd && (conn.buffer[valueStart] == ' '
                                    || conn.buffer[valueStart] == '\t')) {
                                valueStart++;
                            }
                            if (hasControlByte(conn.buffer, valueStart, trailerEnd)) {
                                throw new ProtocolException(400,
                                        "control character in a trailer value");
                            }
                        }
                        conn.pos = trailerEnd + 2;
                        if (blank) {
                            return spool != null ? EMPTY_BODY : usedBytes(body);
                        }
                    }
                }
                // Subtraction, not addition: body.length() + size overflows to a negative
                // for a chunk size near Integer.MAX_VALUE and sails past the cap, after
                // which the loop below grows the buffer toward the declared multi-gigabyte
                // chunk. Four bytes and a "7ffffffd" header was enough for an
                // unauthenticated client to take the process out. Both sides here are
                // non-negative, so there is nothing left to overflow.
                if (spool != null) {
                    if (size > cap - spool.length()) {
                        throw new ProtocolException(413, "chunked body too large");
                    }
                    int left = size;
                    while (left > 0) {
                        if (conn.available() == 0) {
                            requireChunkedProgress(started,
                                    (int) Math.min(Integer.MAX_VALUE, spool.length()));
                            reserveUploadUpTo(charged, conn.available());
                            if (!conn.fill()) {
                                return null;
                            }
                            continue;
                        }
                        int take = Math.min(left, conn.available());
                        if (!spool.write(conn.buffer, conn.pos, take)) {
                            throw new ProtocolException(413, "chunked body too large");
                        }
                        conn.pos += take;
                        left -= take;
                    }
                    while (conn.available() < 2) {
                        requireChunkedProgress(started,
                                (int) Math.min(Integer.MAX_VALUE, spool.length()));
                        if (!conn.fill()) {
                            return null;
                        }
                    }
                    if (conn.buffer[conn.pos] != '\r' || conn.buffer[conn.pos + 1] != '\n') {
                        throw new ProtocolException(400, "malformed chunk terminator");
                    }
                    conn.pos += 2;
                    continue;
                }
                if (size > cap - body.length()) {
                    throw new ProtocolException(413, "chunked body too large");
                }
                // The chunk and its trailing CRLF must both be present before it is taken.
                while (conn.available() < size + 2) {
                    requireChunkedProgress(started, body.length() + conn.available());
                    reserveUploadUpTo(charged, body.length() + conn.available());
                    if (!conn.fill()) {
                        return null;
                    }
                }
                // Reserved for the copy BEFORE it is made, like every other growth
                // point: a budget checked afterwards has already spent what it meant
                // to withhold.
                // Reserved against the capacity this write will leave behind, not the
                // bytes it adds: ensure() doubles, and the doubling is the memory.
                body.ensure(size);
                reserveUploadUpTo(charged, body.bytes().length + conn.available());
                body.put(conn.buffer, conn.pos, size);
                conn.pos += size;
                if (conn.buffer[conn.pos] != '\r' || conn.buffer[conn.pos + 1] != '\n') {
                    throw new ProtocolException(400, "malformed chunk terminator");
                }
                conn.pos += 2;
            }
        } finally {
            // Every path out, exactly like the fixed-length reader: the body
            // arrived, the peer went away, the deadline passed or the process was
            // full. On success the bytes become the request's and stop being an
            // upload in flight.
            http1UploadBytes.addAndGet(-charged[0]);
        }
    }

    // Tops a reservation up to what the caller is now holding.
    //
    // The running total is in the array so that the charge is recorded BEFORE the
    // ceiling is tested: if this throws, the caller's finally still releases what
    // was just taken. Recording it afterwards leaks the last reservation of every
    // refused upload, which is the slowest possible way to run a server out of
    // budget.

    /// The filled prefix of a sink, copied out.
    ///
    /// ByteSink.bytes() is the whole backing array -- capacity, not content -- so
    /// handing it to a caller that reads buffer.length would hand it the padding
    /// too.
    private static byte[] usedBytes(ByteSink sink) {
        byte[] out = new byte[sink.length()];
        System.arraycopy(sink.bytes(), 0, out, 0, out.length);
        return out;
    }

    /// Whether an Expect field asks for nothing but 100-continue.
    ///
    /// It is a comma-separated list, and one member this server cannot satisfy
    /// makes the whole field unsatisfiable -- there is no partial answer to give.
    /// Compared without case folding a token by hand: equalsIgnoreCase is
    /// locale-independent, which toLowerCase is not.
    private static boolean onlyExpects100Continue(String value) {
        int at = 0;
        boolean any = false;
        while (at <= value.length()) {
            int comma = value.indexOf(',', at);
            int end = comma < 0 ? value.length() : comma;
            String token = value.substring(at, end).trim();
            if (token.length() > 0) {
                any = true;
                if (!"100-continue".equalsIgnoreCase(token)) {
                    return false;
                }
            }
            if (comma < 0) {
                break;
            }
            at = comma + 1;
        }
        return any;
    }

    private static void reserveUploadUpTo(long[] charged, long needed)
            throws ProtocolException {
        if (needed <= charged[0]) {
            return;
        }
        long delta = needed - charged[0];
        charged[0] = needed;
        if (http1UploadBytes.addAndGet(delta) > MAX_HTTP1_UPLOAD_BYTES) {
            throw new ProtocolException(503, "too many uploads in flight");
        }
    }

    /// Refuses a chunked body that is not arriving at the floor rate.
    ///
    /// The total is not declared, so the allowance is computed from what has
    /// ARRIVED: at any moment the elapsed time may be one socket timeout plus what
    /// those bytes take at MIN_BODY_BYTES_PER_SECOND. A slow but progressing upload
    /// keeps earning time; one that has stopped delivering does not.
    ///
    /// "Arrived" includes what is BUFFERED for the chunk in progress, not just the
    /// chunks already complete. Counting only completed chunks meant one legal
    /// large chunk earned no time at all while it streamed: a 1 MiB chunk at four
    /// times the floor rate was cut off with a 408 after about fifteen seconds,
    /// because the total stayed zero until the whole of it had landed.
    private static void requireChunkedProgress(long started, int received)
            throws ProtocolException {
        long allowed = SOCKET_TIMEOUT_MILLIS
                + (long) received * 1000L / MIN_BODY_BYTES_PER_SECOND;
        if (System.currentTimeMillis() - started > allowed) {
            throw new ProtocolException(408, "the chunked body did not arrive in time");
        }
    }

    private static int indexOfCrLf(byte[] data, int from) {
        for (int iter = from ; iter + 1 < data.length ; iter++) {
            if (data[iter] == '\r' && data[iter + 1] == '\n') {
                return iter;
            }
        }
        return -1;
    }

    /// The Date header value, formatted at most once a second.
    ///
    /// The header has one-second resolution, so formatting it per response is work
    /// whose result is identical for every request in the same second -- and at
    /// these rates that is thousands of them. Two threads racing here both compute
    /// the same string for the same second, so the only cost of the race is a
    /// duplicated format, never a wrong value.
    private static volatile long dateStampSecond = -1; //NOPMD AvoidUsingVolatile - one-second cache shared by every worker, see above
    private static volatile String dateStampValue; //NOPMD AvoidUsingVolatile - one-second cache shared by every worker, see above
    /// The same stamp as bytes, so writing it costs a copy rather than a
    /// per-character conversion. An HTTP date is fixed width and ASCII, which is
    /// what makes the length a constant.
    private static volatile byte[] dateStampBytes = new byte[HTTP_DATE_LENGTH]; //NOPMD AvoidUsingVolatile - replaced whole, never mutated, see above

    static String currentHttpDate() {
        refreshHttpDate();
        return dateStampValue;
    }

    static byte[] currentHttpDateBytes() {
        refreshHttpDate();
        return dateStampBytes;
    }

    private static void refreshHttpDate() {
        long millis = System.currentTimeMillis();
        long second = millis / 1000L;
        if (second != dateStampSecond) {
            String formatted = Http1Date.format(second * 1000L);
            byte[] bytes = new byte[HTTP_DATE_LENGTH];
            // Fixed width by construction; a formatter that ever returned another
            // length would otherwise write a short or truncated date silently.
            if (formatted.length() != HTTP_DATE_LENGTH) {
                throw new IllegalStateException("HTTP date is not "
                        + HTTP_DATE_LENGTH + " characters: " + formatted);
            }
            for (int iter = 0 ; iter < HTTP_DATE_LENGTH ; iter++) {
                bytes[iter] = (byte) formatted.charAt(iter);
            }
            dateStampValue = formatted;
            dateStampBytes = bytes;
            dateStampSecond = second;
        }
    }

    /// Writes the response, and closes a file-backed one's descriptor however it
    /// goes.
    ///
    /// THE SERVER OWNS THE DESCRIPTOR once a handler hands it over, and on this
    /// path nothing else closes it: the caller traces the failure, drops the
    /// socket and returns without looking at the response. So the close cannot sit
    /// beside the send, which is where it was. A client that resets the connection
    /// before the response head is written makes the HEAD write throw -- before
    /// the file branch is ever reached -- and the descriptor stayed open, counted
    /// against OPEN_FILES for the life of the process. Aborted static requests are
    /// free to send, so a client could repeat that until the process ran out of
    /// descriptors.
    ///
    /// At this scope rather than around the writes, because the head write is
    /// not the only thing above the file branch that can throw: serialising a
    /// deferred JSON body and the two early returns that write a small body in one
    /// syscall are all in front of it.
    private void writeResponse(Conn conn, int fd, long session, Response response,
            boolean keepAlive, boolean headOnly, boolean http11) throws IOException {
        try {
            writeHeadAndBody(conn, fd, session, response, keepAlive, headOnly, http11);
        } finally {
            if (response.fileFd >= 0) {
                StaticFiles.closeFile(response.fileFd);
            }
        }
    }

    private void writeHeadAndBody(Conn conn, int fd, long session, Response response,
            boolean keepAlive, boolean headOnly, boolean http11) throws IOException {
        // A deferred JSON body was rendered before this was called -- see the
        // caller -- into a second reusable buffer rather than the head's, because
        // Content-Length has to be written before it and the head is not built yet.
        byte[] deferred = null;
        int deferredLength = 0;
        if (response.hasDeferredJson) {
            deferred = conn.bodySink().bytes();
            deferredLength = conn.bodySink().length();
        }
        if (conn.mayParkOutput && response.bodyWriter != null && !headOnly
                && !statusForbidsBody(response.status)) {
            final Conn owner = conn;
            final int ownerFd = fd;
            final long ownerSession = session;
            final Response owned = response;
            final boolean ownedKeepAlive = keepAlive;
            final boolean ownedHttp11 = http11;
            StreamSink sink = new StreamSink() {
                @Override
                boolean startsLive() {
                    return true;
                }

                @Override
                OutputStream takeover() throws IOException {
                    owner.mayParkOutput = false;
                    owner.streamTakeover = this;
                    try {
                        writeHeadAndBody(owner, ownerFd, ownerSession, owned, ownedKeepAlive,
                                false, ownedHttp11);
                    } finally {
                        owner.streamTakeover = null;
                    }
                    return direct;
                }
            };
            boolean plain;
            try {
                plain = sink.run(response);
            } finally {
                sink.close();
            }
            if (!plain) {
                return;     // overflowed and was written straight out
            }
            // Now a plain body or file: Content-Length, parked like any other.
        }
        long bodyLength = response.fileFd >= 0 ? response.fileLength
                : (deferred != null ? deferredLength : response.body.length);
        // HEAD is not the only thing that suppresses a body; see statusForbidsBody.
        boolean noBody = headOnly || statusForbidsBody(response.status);
        boolean streamed = response.bodyWriter != null;
        boolean chunked = streamed && http11 && !noBody;
        boolean noLength = statusForbidsLength(response.status) || (streamed && (headOnly || !noBody));
        // A HEAD and a bodiless STATUS are suppressed for different reasons and
        // must advertise different lengths. HEAD describes the representation it
        // is not sending, so it keeps the real figure. A 205 has no
        // representation to describe -- it tells the client to clear its form --
        // so it advertises zero. Reporting the suppressed body's length there
        // would leave a keep-alive client waiting for bytes that never come.
        if (noBody && !headOnly) {
            bodyLength = 0;
        }
        if (headOnly && !streamed && response.describedLength >= 0) {
            bodyLength = response.describedLength;
        }

        // Assembled into the connection's own buffer, as bytes, with no
        // intermediate String. See Conn.out: the StringBuilder-to-String-to-bytes
        // chain this replaces was the largest single source of allocation in the
        // server, and the buffer is reused for the life of the connection.
        conn.reset();
        // Pre-encoded, not re-encoded per response. put(String) walks the string
        // one charAt at a time; these literals are 82 of the ~97 characters a
        // plaintext 200 emits, so writing them that way spent 51 MILLION charAt
        // calls a second at this server's throughput to reproduce bytes that never
        // change. put(byte[]) is a System.arraycopy. Measured before this: 1.36us
        // of user CPU per request against fasthttp's 0.74us, with system time at
        // parity -- the gap was all in our own code, and this is the largest
        // identifiable piece of it.
        if (FAST_HEADERS) {
            if (response.status == 200) {
                conn.put(H_STATUS_200, 0, H_STATUS_200.length);   // overwhelmingly the common case
            } else {
                conn.put(H_VERSION, 0, H_VERSION.length);
                conn.putNumber(response.status);
                conn.put(' ');
                conn.put(reason(response.status));
            }
            conn.put(H_CTYPE, 0, H_CTYPE.length);
            // The same default HTTP/2 applies. The public Response constructor lets a
            // handler pass null, and reaching putContentType with it threw an NPE that
            // dropped the connection without a response -- so one handler behaved two
            // ways depending on the protocol it happened to be answering.
            conn.putContentType(safeContentType(response.contentType));
            // RFC 9110 6.6.1: an origin server with a clock MUST send Date.
            conn.put(H_DATE, 0, H_DATE.length);
            conn.put(currentHttpDateBytes(), 0, HTTP_DATE_LENGTH);
            // Always an explicit length: without it a keep-alive client waits for
            // a close that is not coming. The exception is a status the spec says
            // must not carry one, where the absent header IS the framing.
            if (!noLength) {
                conn.put(H_CLEN, 0, H_CLEN.length);
                conn.putNumber(bodyLength);
            }
            if (keepAlive) {
                conn.put(H_KEEPALIVE, 0, H_KEEPALIVE.length);
            } else {
                conn.put(H_CLOSE, 0, H_CLOSE.length);
            }
        } else {
            // The per-character path this replaces, kept so the two can be
            // measured against each other in one binary.
            conn.put("HTTP/1.1 ");
            conn.putNumber(response.status);
            conn.put(' ');
            conn.put(reason(response.status));
            conn.put("\r\nContent-Type: ");
            // Through the same guard as the fast path above. This branch is the
            // measurement copy, and it had BOTH defects that branch was fixed for: a
            // null content type reached it as an NPE, and a CR/LF one as a second
            // header. A path kept for comparison is still a path that serves.
            conn.put(safeContentType(response.contentType));
            conn.put("\r\nDate: ");
            conn.put(currentHttpDateBytes(), 0, HTTP_DATE_LENGTH);
            if (!noLength) {
                conn.put("\r\nContent-Length: ");
                conn.putNumber(bodyLength);
            }
            conn.put(keepAlive ? "\r\nConnection: keep-alive" : "\r\nConnection: close");
        }
        if (chunked) {
            conn.put("\r\nTransfer-Encoding: chunked");
        }
        if (response.extraHeaders != null) {
            java.util.Iterator it = response.extraHeaders.keySet().iterator();
            while (it.hasNext()) {
                Object key = it.next();
                // A List is several fields of one name; see the HTTP/2 writer.
                Object raw = response.extraHeaders.get(key);
                List several = raw instanceof List ? (List) raw : null;
                int count = several == null ? 1 : several.size();
                for (int each = 0 ; each < count ; each++) {
                    Object value = several == null ? raw : several.get(each);
                    if (key != null && value != null) {
                        String name = String.valueOf(key);
                        String text = String.valueOf(value);
                        // A CR or LF here ENDS the field and starts another, so a value
                        // built from request data -- a decoded query parameter reaches a
                        // handler with real CRLF in it if the client sent %0d%0a -- lets
                        // the client write its own headers, or a second response. That is
                        // response splitting, and it is a cache-poisoning primitive.
                        // Dropped rather than escaped: there is no correct escaping, and a
                        // header the handler could not have meant is not worth sending.
                        if (isServerOwnedHeader(name)) {
                            System.err.println("dropped a response header the server owns: "
                                    + sanitizeForLog(name));
                        } else if (isHeaderName(name) && isHeaderSafe(text)) {
                            conn.put("\r\n");
                            conn.put(name);
                            conn.put(": ");
                            conn.put(text);
                        } else {
                            System.err.println("dropped a response header whose name is "
                                    + "not a token or whose value carries a control character: "
                                    + sanitizeForLog(name));
                        }
                    }
                }
            }
        }
        if (FAST_HEADERS) {
            conn.put(H_END, 0, H_END.length);
        } else {
            conn.put("\r\n\r\n");
        }

        if (streamed) {
            // A bodiless response's writer is closed before the head is written, so
            // the close happens-before anything the client does after reading the
            // status. Closing it after the write let the client run ahead of it.
            if (noBody) {
                response.discard();
            }
            if (conn.streamTakeover != null && !noBody) {
                // Pool mode, a stream that flushed or outgrew its spool: live,
                // but never waiting on the client (see LiveOutput).
                LiveOutput live = new LiveOutput(conn, chunked); // NOPMD CloseResource: StreamSink.run completes it
                live.emit(conn.out, 0, conn.outLength);
                conn.streamTakeover.direct = live;
                return;
            }
            try {
                writeTo(fd, session, conn.out, 0, conn.outLength);
            } catch (IOException | RuntimeException headFailed) {
                response.discard();
                throw headFailed;
            }
            if (!noBody) {
                ResponseOutput output = new ResponseOutput(fd, session, chunked, null, 0); //NOPMD CloseResource - complete flushes on success; failure must abort and the connection owns the socket.
                if (conn.streamTakeover != null) {
                    conn.streamTakeover.direct = output;   // the sink feeds it
                    return;
                }
                writeBody(response.bodyWriter, output);
                output.complete();
            }
            return;
        }

        // Head and body in ONE write when the body is small and already in memory.
        // Two writes are two syscalls and, on a fresh connection, two segments: the
        // client sees the headers, acknowledges, and only then gets the body.
        // Measured against Go, which does one write per response, this was half of
        // our remaining syscall count per request. Above the threshold the copy
        // would cost more than the syscall it saves, and a file body never enters
        // user space at all -- both keep the two-write path.
        if (conn.mayParkOutput) {
            // Pool mode: written as far as the socket takes it now; the rest
            // waits in the reactor for write readiness (see Output), so a slow
            // download never holds a worker for its whole transfer.
            Output output = new Output();
            if (deferred != null) {
                if (!noBody && deferredLength > 0 && deferredLength <= COMBINED_WRITE_LIMIT) {
                    conn.put(deferred, 0, deferredLength);
                    output.add(conn.out, 0, conn.outLength);
                } else {
                    output.add(conn.out, 0, conn.outLength);
                    if (!noBody && deferredLength > 0) {
                        output.add(deferred, 0, deferredLength);
                    }
                }
            } else if (response.fileFd < 0) {
                if (!noBody && response.body.length > 0
                        && response.body.length <= COMBINED_WRITE_LIMIT) {
                    conn.put(response.body, 0, response.body.length);
                    output.add(conn.out, 0, conn.outLength);
                } else {
                    output.add(conn.out, 0, conn.outLength);
                    if (!noBody && response.body.length > 0) {
                        output.add(response.body, 0, response.body.length);
                    }
                }
            } else {
                output.add(conn.out, 0, conn.outLength);
                if (!noBody && response.fileLength > 0) {
                    // Ownership moves to the Output; writeResponse then sees -1.
                    output.file(response.fileFd, response.fileOffset, response.fileLength);
                    response.fileFd = -1;
                }
            }
            conn.output = output;
            if (drainOutput(conn)) {
                conn.output = null;
            }
            return;
        }
        if (deferred != null) {
            // THE SAME LIMIT THE ORDINARY BODY GETS. This path used to copy any
            // deferred body into the head buffer, however large: a big JSON result
            // was then held twice, once in bodySink where it was serialised and
            // again in an "out" that had grown to fit it, and both keep their peak
            // for the life of the connection. Above the limit the copy costs more
            // than the syscall it saves anyway, which is why the branch below
            // stops there.
            if (!noBody && deferredLength > 0 && deferredLength <= COMBINED_WRITE_LIMIT) {
                conn.put(deferred, 0, deferredLength);
                writeTo(fd, session, conn.out, 0, conn.outLength);
                return;
            }
            writeTo(fd, session, conn.out, 0, conn.outLength);
            if (!noBody && deferredLength > 0) {
                writeTo(fd, session, deferred, 0, deferredLength);
            }
            return;
        }
        if (response.fileFd < 0 && !noBody
                && response.body.length > 0
                && response.body.length <= COMBINED_WRITE_LIMIT) {
            conn.put(response.body, 0, response.body.length);
            writeTo(fd, session, conn.out, 0, conn.outLength);
            return;
        }
        writeTo(fd, session, conn.out, 0, conn.outLength);

        if (response.fileFd >= 0) {
            // Closed by writeResponse, whatever happens here -- including a send
            // that fails halfway, and including the writes above that never reach
            // this branch at all.
            if (!noBody) {
                StaticFiles.sendBody(fd, session, response.fileFd, response.fileOffset, response.fileLength);
            }
            return;
        }
        if (!noBody && response.body.length > 0) {
            writeTo(fd, session, response.body, 0, response.body.length);
        }
    }

    private static final class StreamCancelledException extends IOException {
        StreamCancelledException() {
            super("HTTP/2 download cancelled");
        }
    }

    private final class ResponseOutput extends OutputStream {
        private final int fd;
        private final int streamId;
        private final long session;
        private final boolean chunked;
        private final Http2 h2;
        private final byte[] buffer = new byte[16384];
        private final byte[] incoming;
        private int count;
        private boolean closed;
        private boolean failed;

        ResponseOutput(int fd, long session, boolean chunked, Http2 h2, int streamId) {
            this.fd = fd;
            this.session = session;
            this.chunked = chunked;
            this.h2 = h2;
            this.streamId = streamId;
            incoming = h2 == null ? null : new byte[16384];
        }

        private void checkOpen() throws IOException {
            if (closed || failed) {
                throw new IOException("Response output closed or failed");
            }
        }

        @Override
        public void write(int value) throws IOException {
            checkOpen();
            buffer[count++] = (byte) value;
            if (count == buffer.length) {
                flush();
            }
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            checkOpen();
            if (data == null) {
                throw new NullPointerException();
            }
            if (offset < 0 || length < 0 || offset > data.length - length) {
                throw new IndexOutOfBoundsException();
            }
            while (length > 0) {
                int n = Math.min(length, buffer.length - count);
                System.arraycopy(data, offset, buffer, count, n);
                count += n;
                offset += n;
                length -= n;
                if (count == buffer.length) {
                    flush();
                }
            }
        }

        @Override
        public void flush() throws IOException {
            checkOpen();
            try {
                if (count > 0) {
                    if (h2 != null) {
                        h2.streamChunk(streamId, buffer, count, false);
                        drainChunk();
                    } else {
                        if (chunked) {
                            byte[] size = asciiBytes(Integer.toHexString(count) + "\r\n");
                            HttpServer.this.writeTo(fd, session, size, 0, size.length);
                        }
                        HttpServer.this.writeTo(fd, session, buffer, 0, count);
                        if (chunked) {
                            byte[] end = asciiBytes("\r\n");
                            HttpServer.this.writeTo(fd, session, end, 0, end.length);
                        }
                    }
                    count = 0;
                }
            } catch (IOException error) {
                failed = true;
                throw error;
            }
        }

        private void drainChunk() throws IOException {
            for (;;) {
                flushHttp2(fd, session, h2);
                int pending = h2.streamPending(streamId);
                if (pending < 0) {
                    throw new StreamCancelledException();
                }
                if (pending == 0) {
                    return;
                }
                // The peer controls the window. Read its WINDOW_UPDATE or reset;
                // socket deadlines also bound a peer that stops granting credit.
                int n = readFrom(fd, session, incoming, 0, incoming.length);
                if (n <= 0) {
                    throw new IOException("HTTP/2 connection closed");
                }
                h2.receive(incoming, 0, n);
            }
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                try {
                    if (!failed) {
                        flush();
                    }
                } finally {
                    closed = true;
                }
            }
        }

        void complete() throws IOException {
            if (failed) {
                throw new IOException("Response output failed");
            }
            if (!closed) {
                close();
            }
            if (h2 != null) {
                h2.streamChunk(streamId, buffer, 0, true);
                flushHttp2(fd, session, h2);
            } else if (chunked) {
                byte[] end = asciiBytes("0\r\n\r\n");
                HttpServer.this.writeTo(fd, session, end, 0, end.length);
            }
        }
    }

    /// Pre-encoded: this goes out on the body path of every expecting client.
    private static final byte[] CONTINUE_100 = asciiBytes("HTTP/1.1 100 Continue\r\n\r\n");

    /// The response head's fixed bytes, encoded once at class init instead of
    /// character by character per response. CN1_HTTP_FAST_HEADERS=0 restores the
    /// per-character path, which is what the measurement compares against.
    private static final boolean FAST_HEADERS = envInt("CN1_HTTP_FAST_HEADERS", 1) != 0;
    private static final byte[] H_STATUS_200 = asciiBytes("HTTP/1.1 200 OK");
    private static final byte[] H_VERSION    = asciiBytes("HTTP/1.1 ");
    private static final byte[] H_CTYPE      = asciiBytes("\r\nContent-Type: ");
    private static final byte[] H_DATE       = asciiBytes("\r\nDate: ");
    private static final byte[] H_CLEN       = asciiBytes("\r\nContent-Length: ");
    private static final byte[] H_KEEPALIVE  = asciiBytes("\r\nConnection: keep-alive");
    private static final byte[] H_CLOSE      = asciiBytes("\r\nConnection: close");
    private static final byte[] H_END        = asciiBytes("\r\n\r\n");

    private static byte[] asciiBytes(String value) {
        byte[] out = new byte[value.length()];
        for (int iter = 0 ; iter < out.length ; iter++) {
            out[iter] = (byte) value.charAt(iter);
        }
        return out;
    }

    /// True when the joined Transfer-Encoding list ends in `chunked` and carries
    /// nothing this server cannot decode.
    ///
    /// Throws rather than returning false for a list it will not act on: silently
    /// ignoring a coding leaves the body to be read as the next request on the
    /// connection, which is the smuggling case this exists to close.
    private static boolean requireChunkedIsFinalCoding(String value)
            throws ProtocolException {
        String[] codings = splitOn(value, ',');
        int seen = 0;
        for (int iter = 0 ; iter < codings.length ; iter++) {
            String coding = codings[iter].trim();
            // A transfer coding may carry parameters after a semicolon; the coding
            // itself is what decides the framing.
            int semi = coding.indexOf(';');
            if (semi >= 0) {
                coding = coding.substring(0, semi).trim();
            }
            if (coding.length() == 0) {
                continue;
            }
            if (!"chunked".equalsIgnoreCase(coding)) {
                throw new ProtocolException(501, "unsupported transfer coding");
            }
            if (iter != codings.length - 1) {
                throw new ProtocolException(400, "chunked is not the final transfer coding");
            }
            seen++;
        }
        if (seen == 0) {
            throw new ProtocolException(400, "empty Transfer-Encoding");
        }
        return true;
    }

    private static boolean isSpace(byte b) {
        return b == ' ' || b == '\t';
    }

    static int indexOfByte(byte[] data, int from, int to, byte wanted) {
        for (int iter = from ; iter < to ; iter++) {
            if (data[iter] == wanted) {
                return iter;
            }
        }
        return -1;
    }

    static int indexOfCrLfWithin(byte[] data, int from, int to) {
        for (int iter = from ; iter + 1 < to ; iter++) {
            if (data[iter] == '\r' && data[iter + 1] == '\n') {
                return iter;
            }
        }
        return -1;
    }

    static boolean sliceStartsWithIgnoreCase(byte[] data, int start, int length, String ascii) {
        return length >= ascii.length()
                && sliceEqualsIgnoreCase(data, start, ascii.length(), ascii);
    }

    static boolean slicesEqual(byte[] data, int aStart, int aLength, int bStart, int bLength) {
        if (aLength != bLength) {
            return false;
        }
        for (int iter = 0 ; iter < aLength ; iter++) {
            if (data[aStart + iter] != data[bStart + iter]) {
                return false;
            }
        }
        return true;
    }

    // ---- byte-slice helpers -------------------------------------------------
    //
    // Header names and the tokens compared against them are ASCII by definition
    // (RFC 9110 field-name is a token), so a byte-wise comparison with an ASCII
    // fold is exact -- no locale, no decoding, no allocation. These are what let
    // the request path answer "is this connection keep-alive" without building a
    // String.

    private static int foldAscii(int c) {
        return c >= 'A' && c <= 'Z' ? c + ('a' - 'A') : c;
    }

    // The case-folded bytes of an ASCII string, or null if it is not ASCII.
    //
    // Cached per String IDENTITY, because the callers pass literals: "connection"
    // at a given call site is the same object every time, so the fold happens once
    // for the life of the process rather than once per header per request. A miss
    // simply folds again -- the cache is a hint, never a correctness dependency,
    // which is what lets it stay lock-free.

    /// Case-folded header names, packed END TO END in ONE byte\[\].
    ///
    /// Flat on purpose. An array of arrays scatters every entry across the heap and
    /// costs a pointer chase per lookup; this holds all of them contiguously, so a
    /// comparison walks memory the prefetcher already has. It is also one object for
    /// the collector to mark instead of seventeen.
    ///
    /// Keyed by String IDENTITY, because the callers pass literals -- "connection" at
    /// a given call site is the same object every time, so the fold happens once for
    /// the life of the process rather than once per header per request. A miss simply
    /// folds again: the cache is a hint, never a correctness dependency, which is
    /// what lets it stay lock-free.
    private static final int FOLD_CACHE_SLOTS = 16;

    /// One cached fold. Both fields are final, which is the whole point.
    ///
    /// The cache used to be three parallel static arrays and a rotating index, and
    /// a lookup returned the SLOT it had matched. The caller then compared against
    /// that slot while walking the request's headers -- a window in which another
    /// worker could retire the slot and write a different name into its bytes. Two
    /// names of equal length are then indistinguishable, so getHeader answered
    /// with the wrong field, or reported a header that was sent as absent, and
    /// nothing threw. Clearing the key first does not help a reader that already
    /// holds the index.
    ///
    /// Handing back an immutable entry closes that by construction: what the
    /// caller compares against cannot be rewritten, because nothing ever writes to
    /// a published entry.
    private static final class Folded {
        final String key;
        final byte[] bytes;

        Folded(String key, byte[] bytes) {
            this.key = key;
            this.bytes = bytes;
        }
    }

    /// Published by replacement, never by mutation, so a reader either sees an
    /// entry complete or does not see it at all. Two threads that fold the same
    /// name at once may lose one of the two writes; that costs a later refold and
    /// nothing else, which is what keeps this lock free.
    private static volatile Folded[] foldCache = new Folded[0]; //NOPMD AvoidUsingVolatile - replaced whole, never mutated, see above

    /// The folded bytes of `ascii`, or null when it cannot be cached -- not ASCII,
    /// or the cache is full. Null means the caller takes the general path, which
    /// is only slower.
    static byte[] foldedBytes(String ascii) {
        Folded[] snapshot = foldCache;
        for (Folded entry : snapshot) {
            // Identity, not equals: a given call site hands over the same constant
            // every time, so this is a pointer compare and the fold happens once
            // for the life of the process.
            if (entry.key == ascii) { //NOPMD CompareObjectsWithEquals - identity on purpose, see above
                return entry.bytes;
            }
        }
        if (snapshot.length >= FOLD_CACHE_SLOTS) {
            return null;
        }
        int length = ascii.length();
        for (int iter = 0 ; iter < length ; iter++) {
            if (ascii.charAt(iter) > 127) {
                return null;
            }
        }
        byte[] bytes = new byte[length];
        for (int iter = 0 ; iter < length ; iter++) {
            bytes[iter] = (byte) foldAscii(ascii.charAt(iter));
        }
        Folded[] grown = new Folded[snapshot.length + 1];
        System.arraycopy(snapshot, 0, grown, 0, snapshot.length);
        grown[snapshot.length] = new Folded(ascii, bytes);
        foldCache = grown;
        return bytes;
    }

    /// Case-insensitive compare of a slice against already-folded needle bytes.
    static boolean sliceEqualsFolded(byte[] data, int start, int length, byte[] needle) {
        if (length != needle.length) {
            return false;
        }
        for (int iter = 0 ; iter < length ; iter++) {
            if (foldAscii(data[start + iter] & 0xff) != needle[iter]) {
                return false;
            }
        }
        return true;
    }

    /// Folded compare against a constant that is ALREADY folded, so only the bytes
    /// that arrived off the socket have to be folded here.
    static boolean sliceEqualsIgnoreCase(byte[] data, int start, int length, byte[] asciiLower) {
        if (length != asciiLower.length) {
            return false;
        }
        for (int iter = 0 ; iter < length ; iter++) {
            if (foldAscii(data[start + iter] & 0xff) != (asciiLower[iter] & 0xff)) {
                return false;
            }
        }
        return true;
    }

    static boolean sliceEqualsIgnoreCase(byte[] data, int start, int length, String ascii) {
        if (length != ascii.length()) {
            return false;
        }
        for (int iter = 0 ; iter < length ; iter++) {
            if (foldAscii(data[start + iter] & 0xff) != foldAscii(ascii.charAt(iter))) {
                return false;
            }
        }
        return true;
    }

    static boolean sliceContainsIgnoreCase(byte[] data, int start, int length, String ascii) {
        int needle = ascii.length();
        if (needle == 0 || needle > length) {
            return needle == 0;
        }
        int last = start + length - needle;
        for (int at = start ; at <= last ; at++) {
            int iter = 0;
            while (iter < needle
                    && foldAscii(data[at + iter] & 0xff) == foldAscii(ascii.charAt(iter))) {
                iter++;
            }
            if (iter == needle) {
                return true;
            }
        }
        return false;
    }

    /// A non-negative decimal from a slice, or -1 when it is not one.
    ///
    /// Integer.parseInt would need a String first, which is the allocation this
    /// whole representation exists to avoid -- and it is on the path of every
    /// request that carries a body.
    static int sliceToInt(byte[] data, int start, int length) {
        if (length <= 0 || length > 10) {
            return -1;
        }
        long value = 0;
        for (int iter = 0 ; iter < length ; iter++) {
            int c = data[start + iter] & 0xff;
            if (c < '0' || c > '9') {
                return -1;
            }
            value = value * 10 + (c - '0');
            if (value > Integer.MAX_VALUE) {
                return -1;
            }
        }
        return (int) value;
    }

    /// The request target as a String, memoised PER CONNECTION.
    ///
    /// A connection asks for the same handful of targets over and over, so this is a
    /// hit almost every time and the steady state allocates nothing. A miss does
    /// exactly what the code did before and is only slower, never wrong.
    ///
    /// Worth doing because the target was the last per-request String on the
    /// plaintext path, and it cost three objects rather than one: asciiString builds
    /// a char\[\] and String's public constructor copies it into a second.
    ///
    /// PER CONNECTION rather than one shared static table, and that is a
    /// correctness requirement rather than a preference. `java.lang.String.value` is
    /// NOT final in this runtime (only offset and count are), so a String published
    /// through an unsynchronised static array can be observed by another worker with
    /// a null value -- on arm64 that is a real reordering, not a theoretical one. A
    /// Conn reaches its next worker through the executor, which gives the
    /// happens-before edge this needs for free.
    ///
    /// Bounded, because targets are attacker controlled: a query string or path
    /// parameter makes every request unique. Past the cap it stops inserting and
    /// every miss allocates as before -- a performance cliff, never a memory one.
    // DEFAULT OFF. Measured against the same binary at 16 connections, the cache
    // is worth +24% when the zero-copy read is on (159,291 vs 128,111) and -6%
    // when it is off (172,681 vs 183,406). Since the zero-copy read is itself off
    // by default, the case that applies is the one where this costs throughput.
    // Kept behind a switch rather than deleted because the allocation it removes is
    // real -- 2 char[] and a String per request -- and a cheaper lookup might yet
    // win; what is NOT supported is turning it on without re-measuring.
    /// On by default. Sixty-four slots per connection, one reference each.
    ///
    /// With this at 0 internTarget takes its disabled path and calls asciiString
    /// for EVERY request, which allocates a char\[\], a String and the String's own
    /// storage. A per-class allocation profile of /plaintext at 64 connections put
    /// char\[\] + String + byte\[\] at 57% of all bytes allocated -- 424MB, 123MB and
    /// 302MB against a 1.49GB total -- and the request target is the only thing
    /// left materialising on that path once the keep-alive check stopped doing it.
    ///
    /// A benchmark client sends a handful of distinct targets, and a real service
    /// has a bounded route set, so the slot array is small and the hit rate is
    /// high. 64 references per connection is 512 bytes, against the ~180 bytes per
    /// REQUEST the miss path was costing.
    ///
    /// MEASURED: paired A/B, arms alternated inside each rep, six readings at 64
    /// and 256 connections -- +7% to +13% throughput, 6 of 6 in favour, p99 better
    /// in 5 of 6, and allocation 639 -> 411 bytes per request with String
    /// allocations falling from 2,575,425 to 542. The backend suite passed twice.
    ///
    /// NOT MEASURED: a workload whose targets are all DISTINCT, which is what
    /// query strings produce and what an attacker can force. Five attempts to
    /// measure it failed for harness reasons rather than server ones -- 404s reply
    /// Connection: close so varied targets tore down the connection, and driving
    /// wrk from Lua produced 1.5M write errors against 20k requests. The arm is
    /// still worth building if this ever looks suspect.
    ///
    /// What the MISS path costs, from the code rather than a measurement: a hash
    /// over the target, a length compare that fails immediately, then exactly the
    /// asciiString the disabled path performs, plus a reference store. So a miss
    /// adds one pass over a short byte range and allocates nothing extra -- it
    /// cannot allocate MORE than the cache being off, because it stores the very
    /// String that path would have created. That bounds the worst case to a small
    /// constant, which is why this ships on rather than off.
    ///
    /// CN1_HTTP_TARGET_CACHE=0 restores the old behaviour for A/B.
    private static final int TARGET_CACHE_SLOTS =
            envIntAtLeast("CN1_HTTP_TARGET_CACHE", 64, 0);

    /// The longest target worth memoising, and worth HOLDING.
    ///
    /// A route repeated on one connection is short; a target near MAX_HEADER_BYTES
    /// is not a route, it is a query string, and caching sixty-four of those would
    /// let a client that never sends a body hold megabytes per connection for as
    /// long as it keeps the connection open. 512 leaves ample room for a real path
    /// with parameters and none for that.
    private static final int MAX_CACHED_TARGET_BYTES = 512;

    /// The largest per-connection buffer worth carrying across an idle wait.
    ///
    /// The head buffer and the body sink both grow to fit and never shrink, which
    /// is what makes them cheap per request. Across a wait that may last as long as
    /// the client likes, a buffer sized by one big response is just retention, so
    /// anything past this is dropped and rebuilt. Comfortably above
    /// COMBINED_WRITE_LIMIT, so the steady-state buffers survive.
    static final int MAX_IDLE_BUFFER_BYTES = 16 * 1024;
    /// The largest response sink a VtHost keeps between connections.
    static final int MAX_SPARE_SINK_BYTES = 1024 * 1024;

    // Read straight into the thread's reusable buffer instead of a fresh array.
    // A switch because it is the kind of change that has to be A/B measurable
    // against the allocation it removes -- an optimisation that costs more than it
    // saves looks exactly like one that works until somebody measures the thing it
    // was supposed to improve.

    /// Read straight into the thread's reusable buffer instead of a fresh array.
    ///
    /// ON by default. It removes 95% of the per-request byte\[\] allocations
    /// (1.04 to 0.054 per request).
    ///
    /// MODES, because the throughput answer turned out to depend on the route and
    /// two earlier readings here were both wrong:
    ///
    /// 0  read with recv() into the worker's reusable scratch, then copy into a
    /// fresh byte\[\] sized to the read. Allocates once per request.
    /// 1  read straight into this thread's foreign (off-heap) buffer and parse
    /// where the bytes land. Allocates nothing.
    /// 2  DIAGNOSTIC. Identical native to mode 1, identical Java to mode 0: read
    /// into the foreign buffer and immediately copy it into a heap array. It
    /// exists to split mode 1's two differences from mode 0 -- the syscall and
    /// the off-heap object living in a Java field -- because measuring only 0
    /// against 1 cannot say which of them moved the number.
    ///
    /// Paired measurement on an idle Linux box, same binary, 3 reps, median req/s:
    ///
    /// /plaintext   mode 0 = 262961   mode 1 = 233800   mode 1 is 11% SLOWER
    /// /json        mode 0 = 167851   mode 1 = 176876   mode 1 is  5% FASTER
    ///
    /// That split is the whole reason the modes are here. Earlier comments in this
    /// spot claimed first a flat 30% loss and then no cost at all; the first was
    /// measured against a machine running a compile, the second was an A/B too
    /// noisy to resolve an 11% effect and should have been reported as a failed
    /// measurement rather than a result.
    ///
    /// WHAT THE BISECTION FOUND. Mode 2 lands on mode 0 on BOTH routes -- 250962
    /// against 249524 on /plaintext, 159168 against 158972 on /json -- so the
    /// native read costs nothing and is not what moved either number. Since mode 2
    /// differs from mode 1 only in copying the bytes into a heap array, the whole
    /// effect, in both directions, is the cost of keeping a FOREIGN off-heap array
    /// in a Java field:
    ///
    /// /json        mode 1 gains 5.3% over mode 2 -- the route is allocation
    /// bound, so not allocating a per-request array is worth more
    /// than the collector's extra work.
    /// /plaintext   mode 1 loses 4.2% to mode 2 -- little GC pressure here, so
    /// the saved allocation buys little while the off-heap cost is
    /// paid on every traversal: `Conn.buffer` points outside the
    /// heap, so the fast range check in the mark path fails and the
    /// object has to be resolved as an immortal root instead.
    ///
    /// The default is therefore a judgement about the workload rather than a fact
    /// about the code, which is why the switch is left in place.
    private static final int ZERO_COPY_MODE = envInt("CN1_HTTP_ZERO_COPY", 1);
    /// On under virtual threads too, since the reason it was not is gone.
    ///
    /// WHAT THIS USED TO SAY, AND WHY IT WAS WRONG. It read that combining the two
    /// was unsafe because the zero-copy read hands back a HOST thread's buffer and
    /// a virtual thread could resume elsewhere, and it cited an attempt that
    /// "passed the virtual-thread suite 21/21 and then produced a TRUNCATED
    /// RESPONSE on the dispatching path: authGuardsMutatingRoutes read a reply it
    /// could not parse, once".
    ///
    /// That truncation was not the buffer refactor. It was the missing
    /// parsedFromBuffer guard in fill() -- see the comment there, which records
    /// the same two symptoms (transactionRollsBack timing out at 15.05s with
    /// status -1, authGuardsMutatingRoutes reading an empty body, about 2 runs in
    /// 6) and says in as many words that it "never appeared under virtual threads
    /// because ZERO_COPY_READ is off there". Turning zero-copy on under virtual
    /// threads is exactly what first exposed that bug; the refactor was blamed,
    /// reverted, and the real defect found and fixed afterwards without anyone
    /// going back to correct the verdict.
    ///
    /// The sharing hazard is handled by that same guard rather than by keeping the
    /// paths apart. Several virtual threads do multiplex onto one host thread, but
    /// fill() either releases the borrow when nothing has been parsed out of it or
    /// calls detachPreservingOffsets before any second read, so a virtual thread
    /// that parks mid-request already owns a private copy and no other thread's
    /// read can overwrite live slices.
    ///
    /// What it costs to leave off: a per-request byte\[\] copy on every request. The
    /// census measured 223 bytes per request when this path was copying and none
    /// when it was not, against 662 bytes per request total on /plaintext.
    ///
    /// CN1_HTTP_ZERO_COPY=0 still disables it entirely.
    private static final boolean ZERO_COPY_READ = ZERO_COPY_MODE != 0;

    /// Reuse one Request per connection instead of allocating one per request.
    ///
    /// Request and Response were the whole of what /plaintext still allocated once
    /// the borrowed-buffer copy went -- 80 and 88 bytes, one of each, every
    /// request -- so this is half of what was left. The allocation half is exact
    /// and was measured directly: Request disappears from the profile and the
    /// route falls from 168.2 to 88.2 bytes per request. Throughput, thirteen
    /// interleaved pairs in one binary with the arm order rotating, is a median
    /// +13.6% and ahead in 12 of 13, p99 better in 10.
    ///
    /// A profiled build shows only +2.3% for the same change, and that is not a
    /// contradiction: the profiler taxes every allocation, so the server is slower,
    /// allocates less per second, and the collector it is being spared matters
    /// less. The non-profiled figure is the one that describes a real deployment.
    ///
    /// CN1_HTTP_POOL_REQUEST=0 restores the allocating path -- kept for the same
    /// reason ZERO_COPY_MODE keeps its switch, so the comparison stays runnable
    /// rather than having to be rebuilt.
    private static final boolean POOL_REQUEST = envInt("CN1_HTTP_POOL_REQUEST", 1) != 0;

    static String asciiString(byte[] data, int start, int length) {
        char[] chars = new char[length];
        for (int iter = 0 ; iter < length ; iter++) {
            chars[iter] = (char) (data[start + iter] & 0xff);
        }
        return new String(chars);
    }

    static String lowerCaseString(byte[] data, int start, int length) {
        char[] chars = new char[length];
        for (int iter = 0 ; iter < length ; iter++) {
            chars[iter] = (char) foldAscii(data[start + iter] & 0xff);
        }
        return new String(chars);
    }

    /// The interned constant for a known method, or null.
    ///
    /// Returning a constant rather than a fresh String means the common methods
    /// cost nothing, and it makes the identity comparisons elsewhere in this file
    /// safe as well as the equals ones.
    static String knownMethod(byte[] data, int start, int length) {
        // The folded compare that used to guard this one was redundant: an EXACT
        // match implies a folded match, so it could only ever agree with the test
        // below it, at the cost of a second walk of the same bytes -- with a
        // foldAscii call per character on both sides -- for every request.
        for (int iter = 0 ; iter < KNOWN_METHOD_BYTES.length ; iter++) {
            if (sliceEquals(data, start, length, KNOWN_METHOD_BYTES[iter])) {
                return KNOWN_METHODS[iter];
            }
        }
        return null;
    }

    /// Exact compare against a constant already held as bytes. Exact, not
    /// folded: HTTP methods are case SENSITIVE.
    private static boolean sliceEquals(byte[] data, int start, int length, byte[] ascii) {
        if (length != ascii.length) {
            return false;
        }
        for (int iter = 0 ; iter < length ; iter++) {
            if (data[start + iter] != ascii[iter]) {
                return false;
            }
        }
        return true;
    }

    /// The reason phrase of a status (`401` -> `Unauthorized`), as written on
    /// the status line and in the `error` member of a default error body.
    public static String reasonPhrase(int status) {
        return reason(status);
    }

    /// The reason phrase of a status, as RFC 9110 and the registry it points to
    /// have it. Nothing reads the phrase, but a status line that says
    /// `302 OK` is the first thing anybody debugging with curl sees.
    private static String reason(int status) {
        switch (status) {
            case 100: return "Continue";
            case 101: return "Switching Protocols";
            case 200: return "OK";
            case 201: return "Created";
            case 202: return "Accepted";
            case 203: return "Non-Authoritative Information";
            case 204: return "No Content";
            case 205: return "Reset Content";
            case 206: return "Partial Content";
            case 300: return "Multiple Choices";
            case 301: return "Moved Permanently";
            case 302: return "Found";
            case 303: return "See Other";
            case 304: return "Not Modified";
            case 307: return "Temporary Redirect";
            case 308: return "Permanent Redirect";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 402: return "Payment Required";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 406: return "Not Acceptable";
            case 407: return "Proxy Authentication Required";
            case 408: return "Request Timeout";
            case 409: return "Conflict";
            case 410: return "Gone";
            case 411: return "Length Required";
            case 412: return "Precondition Failed";
            case 413: return "Content Too Large";
            case 414: return "URI Too Long";
            case 415: return "Unsupported Media Type";
            case 416: return "Range Not Satisfiable";
            case 417: return "Expectation Failed";
            case 421: return "Misdirected Request";
            case 422: return "Unprocessable Content";
            case 425: return "Too Early";
            case 426: return "Upgrade Required";
            case 428: return "Precondition Required";
            case 429: return "Too Many Requests";
            case 431: return "Request Header Fields Too Large";
            case 451: return "Unavailable For Legal Reasons";
            case 500: return "Internal Server Error";
            case 501: return "Not Implemented";
            case 502: return "Bad Gateway";
            case 503: return "Service Unavailable";
            case 504: return "Gateway Timeout";
            case 505: return "HTTP Version Not Supported";
            default: break;
        }
        // A status nobody registered: named by its class, which is how a
        // client is told to read one it does not know.
        if (status < 200) {
            return "Informational";
        }
        if (status < 300) {
            return "Success";
        }
        if (status < 400) {
            return "Redirection";
        }
        return status < 500 ? "Client Error" : "Server Error";
    }

    private static int indexOfHeaderEnd(byte[] data, int from) {
        for (int iter = from ; iter + 3 < data.length ; iter++) {
            if (data[iter] == '\r' && data[iter + 1] == '\n'
                    && data[iter + 2] == '\r' && data[iter + 3] == '\n') {
                return iter;
            }
        }
        return -1;
    }

    private static String[] splitOn(String value, char sep) {
        List parts = new ArrayList();
        int pos = 0;
        while (true) {
            int next = value.indexOf(sep, pos);
            if (next < 0) {
                parts.add(value.substring(pos));
                break;
            }
            parts.add(value.substring(pos, next));
            pos = next + 1;
        }
        String[] out = new String[parts.size()];
        for (int iter = 0 ; iter < out.length ; iter++) {
            out[iter] = (String) parts.get(iter);
        }
        return out;
    }
}
