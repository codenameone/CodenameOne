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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// One HTTP/2 connection, on nghttp2.
///
/// The framing is not implemented here and should not be: HPACK alone is a static
/// table, a dynamic table with eviction and Huffman coding, and flow control,
/// stream state, CONTINUATION reassembly and GOAWAY are all their own problems.
/// nghttp2 owns those. This class owns the shape of the boundary.
///
/// Java PULLS from the session rather than being called back into. nghttp2 is
/// callback-driven, but a C callback that reaches into the VM has to survive
/// dead-code elimination and must not run while the collector is moving; the
/// callbacks instead accumulate completed requests and this class takes them.
public final class Http2 {
    /// The ALPN identifier. There is no upgrade handshake for h2 over TLS.
    public static final String ALPN = "h2";

    private long session;

    private Http2(long session) {
        this.session = session;
    }

    /// A new server session, with the SETTINGS preface already queued.
    public static Http2 create() throws IOException {
        long s = createImpl();
        if (s == 0) {
            throw new IOException("Could not create an HTTP/2 session");
        }
        return new Http2(s);
    }

    /// One request, once the client has finished sending it.
    public static final class Stream {
        final int id;
        final String method;
        final String path;
        final String authority;
        final Map headers;
        final byte[] body;
        private Http2 owner;
        private long bodyLength;
        private boolean streaming;

        Stream(int id, String method, String path, String authority, Map headers, byte[] body) {
            this.id = id;
            this.method = method;
            this.path = path;
            this.authority = authority;
            this.headers = headers;
            this.body = body;
            this.bodyLength = body == null ? 0 : body.length;
        }

        /// Whether this request was delivered at the end of its HEADERS, before its body:
        /// true for content-type starting with "application/grpc" (ASCII case-insensitive),
        /// whose body then arrives through takeData.
        public boolean isStreaming() {
            return streaming;
        }

        public int getId() {
            return id;
        }

        public String getMethod() {
            return method;
        }

        /// Path and query, from the :path pseudo-header.
        public String getPath() {
            return path;
        }

        /// From :authority, which is what Host is in HTTP/1.1.
        public String getAuthority() {
            return authority;
        }

        /// Lower-cased names, as HTTP/2 requires them on the wire.
        public Map getHeaders() {
            return headers;
        }

        /// The body as it ARRIVED, so the caller can check it before decoding.
        /// Empty when the body was spooled; see [#takeBodyFd].
        public byte[] getBody() {
            return body;
        }

        /// The descriptor of a body that went to disk on arrival (an unlinked
        /// temporary file), or -1 when it is in [#getBody]. Handed over once:
        /// the caller owns closing it, and a second call answers -1. Must be
        /// called before the next [Http2#nextRequest], which frees an unclaimed
        /// one.
        public int takeBodyFd() {
            Http2 from = owner;
            owner = null;
            return from == null || from.session == 0 ? -1 : bodyFdImpl(from.session);
        }

        /// The body's whole length, wherever it is.
        public long getBodyLength() {
            return bodyLength;
        }

        public String getBodyAsString() {
            if (body == null || body.length == 0) {
                return null;
            }
            try {
                return new String(body, "UTF-8");
            } catch (IOException err) {
                return new String(body);
            }
        }
    }

    /// Feeds received bytes to the session.
    public void receive(byte[] buffer, int offset, int length) throws IOException {
        checkRange(buffer, offset, length);
        if (receiveImpl(session, buffer, offset, length) < 0) {
            throw new IOException("HTTP/2 framing error");
        }
    }

    /// The next completed request, or null. A stream is complete only when
    /// END_STREAM arrives -- on the HEADERS frame for a request with no body, on
    /// the last DATA frame otherwise.
    public Stream nextRequest() {
        int id = nextRequestImpl(session);
        if (id < 0) {
            return null;
        }
        Map headers = new LinkedHashMap();
        int count = headerCountImpl(session);
        for (int iter = 0 ; iter < count ; iter++) {
            String name = headerNameImpl(session, iter);
            if (name != null) {
                String value = headerValueImpl(session, iter);
                Object existing = headers.get(name);
                if (existing == null) {
                    headers.put(name, value);
                } else {
                    // A repeated field is COMBINED, not replaced. HTTP/2 lets a client
                    // split its cookies across several fields for better compression,
                    // and overwriting meant a session cookie sent in an earlier field
                    // vanished -- an authenticated request answered as anonymous.
                    // Cookie joins on "; " and everything else on ",", which is what
                    // RFC 9110 says a repeated field line means.
                    String separator = "cookie".equalsIgnoreCase(name) ? "; " : ",";
                    headers.put(name, String.valueOf(existing) + separator + value);
                }
            }
        }
        Stream stream = new Stream(id, methodImpl(session), pathImpl(session),
                authorityImpl(session), headers, bodyImpl(session));
        // Decided by the same rule the native applies (cn1H2IsGrpc), on the
        // first content-type field; a repeated one was joined with "," above, which
        // leaves the first value at the front.
        stream.streaming = isGrpc(headers.get("content-type"));
        long length = bodyLengthImpl(session);
        if (length > stream.bodyLength) {
            // Spooled. The descriptor stays the session's -- freed with the
            // request at the next nextRequest() -- until takeBodyFd claims it,
            // so a stream refused before its body is looked at leaks nothing.
            stream.owner = this;
            stream.bodyLength = length;
        }
        return stream;
    }

    /// - `extraHeaders`: "name: value" strings. Connection-specific headers are
    /// dropped, because HTTP/2 forbids them, and names are lower-cased, because a
    /// capital letter is a protocol error the peer resets the stream over.
    public boolean respond(int streamId, int status, String contentType, List extraHeaders, byte[] body)
            throws IOException {
        int rc = respondImpl(session, streamId, String.valueOf(status),
                headerBytes(contentType, extraHeaders), body);
        if (rc == OVER_BODY_BUDGET) {
            // Not a failure: the body was refused because submitting it would
            // cross the process-wide ceiling, and NOTHING was allocated or
            // charged. The caller answers 503 instead. Reported rather than
            // thrown because it is an ordinary load condition, and because the
            // reservation has to be the same step as the allocation -- a limit
            // the caller tests beforehand is two steps with a gap in the middle,
            // which is how two sessions both passed a 64MB check and then held
            // 80MB between them.
            return false;
        }
        if (rc != 0) {
            throw new IOException("Could not submit an HTTP/2 response on stream " + streamId);
        }
        return true;
    }

    /// respondImpl's answer when the body would cross the ceiling.
    static final int OVER_BODY_BUDGET = -2;

    /// The ceiling for outstanding response bodies across the process.
    ///
    /// Set once, and enforced natively where the memory is actually taken.
    /// The request-body rules HttpServer applies to HTTP/1, for this protocol
    /// too: the largest body taken, and the size past which it is written to an
    /// unlinked temporary file in `dir` (null for the system's) as it arrives.
    public static void setBodyLimits(long limit, int spoolThreshold, String dir) {
        setBodyLimitsImpl(limit, spoolThreshold, dir);
    }

    public static void setMaxBodyBytes(long limit) {
        setMaxBodyBytesImpl(limit);
    }

    /// The ceiling for outstanding FILE-backed bodies across the process.
    ///
    /// Enforced natively for the same reason as the byte ceiling: the slot has to
    /// be taken in the same step as the descriptor, or every worker finishing at
    /// once passes the check before any of them counts.
    public static void setMaxFileBodies(int limit) {
        setMaxFileBodiesImpl(limit);
    }

    /// Responds with a range of an open file, without reading it into the heap.
    ///
    /// HTTP/2 cannot use sendfile -- the bytes have to become DATA frames -- but that
    /// is not a reason to materialise the whole file first. Reading it in cost the
    /// file's size in Java plus the same again in the native copy, so a large enough
    /// public file turned one request into an OutOfMemoryError, which the handler's
    /// `catch (Exception)` does not catch. The provider reads each frame straight out
    /// of the descriptor instead, so the memory is one frame regardless of size, and
    /// nghttp2's flow control decides the pace.
    ///
    /// The descriptor is owned by the session from here: it is closed when the stream
    /// reaches EOF, when it is reset early, and when the session is torn down.
    public boolean respondFile(int streamId, int status, String contentType, List extraHeaders,
            int fd, long offset, long length) throws IOException {
        int rc = respondFileImpl(session, streamId, String.valueOf(status),
                headerBytes(contentType, extraHeaders), fd, offset, length);
        if (rc == OVER_BODY_BUDGET) {
            // The descriptor ceiling was reached and NOTHING was taken -- the
            // caller still owns the fd and has to close it. Reported rather than
            // thrown because it is an ordinary load condition.
            return false;
        }
        if (rc != 0) {
            throw new IOException("Could not submit an HTTP/2 file response on stream "
                    + streamId);
        }
        return true;
    }

    /// Starts a response with one bounded chunk supplied at a time by the server.
    public boolean respondStream(int streamId, int status, String contentType, List headers)
            throws IOException {
        int rc = respondStreamImpl(session, streamId, String.valueOf(status), headerBytes(contentType, headers));
        if (rc == OVER_BODY_BUDGET) {
            return false;
        }
        if (rc != 0) {
            throw new IOException("Could not start HTTP/2 streamed response");
        }
        return true;
    }

    /// Supplies the next chunk after the previous one has drained.
    public void streamChunk(int streamId, byte[] bytes, int length, boolean end) throws IOException {
        checkRange(bytes, 0, length);
        if (length > 16384 || streamChunkImpl(session, streamId, bytes, length, end) != 0) {
            throw new IOException("HTTP/2 streamed response closed or not drained");
        }
    }

    /// Ends a stream started with respondStream by sending a trailing HEADERS frame
    /// (END_STREAM) carrying these header lines ("name: value" strings, same encoding
    /// rules as respond's extraHeaders), after every chunk already queued with
    /// streamChunk has been sent. streamChunk(..., end=true) must not also be called.
    public void streamEnd(int streamId, List trailers) throws IOException {
        if (streamEndImpl(session, streamId, trailerBytes(trailers)) != 0) {
            throw new IOException("HTTP/2 streamed response closed or trailers invalid");
        }
    }

    /// The request-body bytes of a streaming request received since the last call,
    /// or null when none are buffered. Never blocks.
    public byte[] takeData(int streamId) {
        return takeDataImpl(session, streamId);
    }

    /// 0 = the peer may still send data, 1 = the peer ended its side (END_STREAM seen;
    /// data may still be buffered for takeData), -1 = the stream was reset or is gone.
    public int remoteState(int streamId) {
        return remoteStateImpl(session, streamId);
    }

    /// Aborts a failed response without terminating other streams in the session.
    public void resetStream(int streamId) throws IOException {
        if (resetStreamImpl(session, streamId) != 0) {
            throw new IOException("Could not reset HTTP/2 stream " + streamId);
        }
    }

    /// Resets a stream whose request the application never saw, with
    /// REFUSED_STREAM, which tells the peer it may safely send it again.
    public void refuseStream(int streamId) throws IOException {
        if (refuseStreamImpl(session, streamId) != 0) {
            throw new IOException("Could not refuse HTTP/2 stream " + streamId);
        }
    }

    /// Unsent bytes, or -1 if the stream has closed or been reset.
    public int streamPending(int streamId) {
        return streamPendingImpl(session, streamId);
    }

    /// Runs the session's output side and returns the bytes to put on the wire.
    /// Empty when there is nothing pending.
    public byte[] drain() throws IOException {
        if (pumpImpl(session) != 0) {
            throw new IOException("HTTP/2 session failed");
        }
        return drainImpl(session);
    }

    /// The streams that have closed since the last call, as (stream id, HTTP/2
    /// error code) pairs; null when none have. Code 0 is a stream whose response
    /// was sent in full; anything else is one reset before it was. A reset the
    /// PEER sent with NO_ERROR is reported as -1, not 0: it closes with code 0 too,
    /// and is no proof the response arrived. The server ends
    /// a request's span here, since a body the peer's flow-control window holds
    /// back is sent turns after it was submitted.
    public int[] closedStreams() {
        return session == 0 ? null : closedStreamsImpl(session);
    }

    /// False once the session is finished and the connection can be closed.
    public boolean isAlive() {
        return wantsMoreImpl(session);
    }

    /// Whether a stream is under way: a request still arriving, or a response the peer
    /// has not taken all of. Without one the connection is idle.
    public boolean hasOpenStreams() {
        return session != 0 && hasOpenStreamsImpl(session);
    }

    /// Heap held by response bodies that have been submitted and not yet fully
    /// written, which is NOT what drain() empties: that buffer is what nghttp2
    /// has already serialised. nghttp2 pulls from a submitted body only as the
    /// peer's flow-control window allows, so a client that stops sending
    /// WINDOW_UPDATE leaves every body it asked for sitting here. A caller that
    /// keeps submitting has to look at this figure rather than at what it just
    /// handed over, because a flush that could write nothing frees nothing.
    public long pendingBodyBytes() {
        return session == 0 ? 0 : pendingBodyBytesImpl(session);
    }

    /// File-backed response bodies outstanding across the PROCESS, not this
    /// session. Such a body holds a descriptor and no heap, so it is invisible to
    /// pendingBodyBytes, and descriptors are a process resource: bounding them
    /// per connection still multiplies by the connection count, and exhausting
    /// them stops the process opening sockets or files at all.
    public static int pendingBodyFiles() {
        return pendingBodyFilesImpl();
    }

    /// Response-body heap outstanding across the PROCESS rather than this session.
    /// The per-session figure says what one connection holds; a limit on that is a
    /// limit per connection, and the connection ceiling is in the thousands, so it
    /// bounds nothing about the machine.
    public static long pendingBodyBytesAll() {
        return pendingBodyBytesAllImpl();
    }

    public void close() {
        if (session != 0) {
            long s = session;
            session = 0;
            destroyImpl(s);
        }
    }

    private static native long createImpl();

    /// Refuses a slice that does not lie inside the array.
    ///
    /// The natives below index the array through the pointer they are handed and
    /// ParparVM adds no bounds check of its own, so a bad offset is a native read
    /// or write of whatever is next in the heap rather than an exception. The
    /// JavaSE arm gets this free from its stream APIs, which is why such a bug is
    /// invisible on the simulator and only appears once packaged. The subtraction
    /// avoids the overflow that `offset + length` has.
    private static void checkRange(byte[] buffer, int offset, int length) {
        if (buffer == null) {
            throw new NullPointerException("buffer");
        }
        if (offset < 0 || length < 0 || length > buffer.length - offset) {
            throw new IndexOutOfBoundsException("offset " + offset + ", length "
                    + length + ", buffer " + buffer.length);
        }
    }

    private static native int receiveImpl(long session, byte[] buffer, int offset, int length);
    private static native int pumpImpl(long session);
    private static native int pendingOutputImpl(long session);
    private static native byte[] drainImpl(long session);
    private static native int[] closedStreamsImpl(long session);
    private static native int nextRequestImpl(long session);
    private static native String methodImpl(long session);
    private static native String pathImpl(long session);
    private static native String authorityImpl(long session);
    private static native int headerCountImpl(long session);
    private static native String headerNameImpl(long session, int index);
    private static native String headerValueImpl(long session, int index);
    private static native byte[] bodyImpl(long session);
    private static native int bodyFdImpl(long session);
    private static native long bodyLengthImpl(long session);
    private static native void setBodyLimitsImpl(long limit, int threshold, String dir);
    /// The header block both response forms send, as "name: value" lines.
    ///
    /// BYTES, one per character, and not a String for the native to encode. A
    /// field value is octets: the server's own validation accepts anything from
    /// 0x20 to 0xff except 0x7f -- obs-text included -- and says it tests "the
    /// byte that will be emitted", which is exactly what the HTTP/1.1 writer does
    /// when it narrows each char with a cast. Handing the native a String meant
    /// stringToUTF8 encoded it instead, so a handler returning U+00E9 sent one
    /// byte over HTTP/1.1 and two over h2: the same response, different octets,
    /// decided by which protocol the client negotiated.
    ///
    /// This is the exact inverse of newStringFromAsciiLen, which is how the
    /// inbound natives turn a request's header bytes into chars -- so the two
    /// directions agree again.
    private static byte[] headerBytes(String contentType, List extraHeaders) {
        StringBuilder joined = new StringBuilder();
        joined.append("content-type: ").append(contentType == null
                ? "application/octet-stream" : contentType);
        if (extraHeaders != null) {
            for (Object header : extraHeaders) {
                joined.append('\n').append(String.valueOf(header));
            }
        }
        return HeaderLines.narrowed(joined.toString());
    }

    private static native int respondFileImpl(long session, int streamId, String status,
            byte[] headerLines, int fd, long offset, long length);
    private static native void setMaxBodyBytesImpl(long limit);

    private static native void setMaxFileBodiesImpl(int limit);

    private static native int respondStreamImpl(long session, int streamId, String status, byte[] headers);
    private static native int streamChunkImpl(long session, int streamId, byte[] bytes, int length, boolean end);
    private static native int resetStreamImpl(long session, int streamId);
    private static native int refuseStreamImpl(long session, int streamId);
    private static native int streamPendingImpl(long session, int streamId);
    private static native int streamEndImpl(long session, int streamId, byte[] trailers);
    private static native byte[] takeDataImpl(long session, int streamId);
    private static native int remoteStateImpl(long session, int streamId);

    /// The trailer block: headerBytes' encoding without a content-type line.
    private static byte[] trailerBytes(List trailers) {
        StringBuilder joined = new StringBuilder();
        if (trailers != null) {
            for (Object header : trailers) {
                if (joined.length() > 0) {
                    joined.append('\n');
                }
                joined.append(String.valueOf(header));
            }
        }
        return HeaderLines.narrowed(joined.toString());
    }

    /// "application/grpc" as a prefix, ASCII case folded by hand: toLowerCase is
    /// locale sensitive and there is no root locale to ask for.
    ///
    /// Must agree with the native `cn1H2IsGrpc`, which already routed the stream's
    /// DATA to the streaming path: both test the same prefix on the first
    /// content-type value (a joined repeat still starts with it).
    static boolean isGrpc(Object contentType) {
        if (!(contentType instanceof String)) {
            return false;
        }
        String value = (String) contentType;
        String prefix = "application/grpc";
        return value.length() >= prefix.length() && value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static native int respondImpl(long session, int streamId, String status,
                                          byte[] headerLines, byte[] body);
    private static native boolean wantsMoreImpl(long session);
    private static native boolean hasOpenStreamsImpl(long session);
    private static native long pendingBodyBytesImpl(long session);
    private static native int pendingBodyFilesImpl();
    private static native long pendingBodyBytesAllImpl();
    private static native void destroyImpl(long session);
}
