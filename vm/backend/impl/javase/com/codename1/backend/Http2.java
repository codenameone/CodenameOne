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

import com.codename1.backend.h2.H2Connection;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// HTTP/2 for the local Java SE runtime, on the pure-Java [H2Connection].
///
/// The packaged binary's twin is nghttp2; this one has the same public surface
/// so the shared server code needs no target-specific branch. The local runtime
/// does not terminate TLS, so it is reached only by h2c with prior knowledge --
/// which is how gRPC talks over cleartext, and what the development loop needs
/// to serve and test gRPC services.
///
/// Header names and values are one char per octet, as the native side hands
/// them over.
public final class Http2 {
    /// The ALPN protocol identifier, needed by the shared code.
    public static final String ALPN = "h2";

    private static volatile long maxBodyBytes = 64L * 1024 * 1024; //NOPMD AvoidUsingVolatile - set once at startup before any session exists, read by every session

    private final H2Connection connection = new H2Connection(true);

    private Http2() {
        connection.setMaxBody(maxBodyBytes);
    }

    /// @return a new server session
    /// @throws IOException never on this arm; kept for the shared signature
    public static Http2 create() throws IOException {
        return new Http2();
    }

    /// One request, as handed to the shared server.
    public static final class Stream {
        private final int id;
        private final String method;
        private final String path;
        private final String authority;
        private final Map headers;
        private final byte[] body;
        private final boolean streaming;

        Stream(int id, String method, String path, String authority, Map headers, byte[] body,
                boolean streaming) {
            this.id = id;
            this.method = method;
            this.path = path;
            this.authority = authority;
            this.headers = headers;
            this.body = body;
            this.streaming = streaming;
        }

        public int getId() {
            return id;
        }

        public String getMethod() {
            return method;
        }

        public String getPath() {
            return path;
        }

        public String getAuthority() {
            return authority;
        }

        public Map getHeaders() {
            return headers;
        }

        public byte[] getBody() {
            return body;
        }

        /// Never spooled on this arm: bodies are bounded by the body limit and
        /// held in memory.
        ///
        /// @return -1
        public int takeBodyFd() {
            return -1;
        }

        public long getBodyLength() {
            return body == null ? 0 : body.length;
        }

        public String getBodyAsString() {
            if (body == null) {
                return null;
            }
            try {
                return new String(body, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                return null;
            }
        }

        /// Whether this request was delivered at the end of its HEADERS, before
        /// its body: true for a content type starting with `application/grpc`,
        /// whose body then arrives through [Http2#takeData].
        ///
        /// @return true for a streaming request
        public boolean isStreaming() {
            return streaming;
        }
    }

    public void receive(byte[] buffer, int offset, int length) throws IOException {
        if (!connection.receive(buffer, offset, length) && connection.isDead()) {
            throw new IOException("HTTP/2 framing error: " + connection.getDeathReason());
        }
    }

    public Stream nextRequest() {
        H2Connection.Stream s = connection.nextReady();
        if (s == null) {
            return null;
        }
        Map headers = new LinkedHashMap();
        String method = null;
        String path = null;
        String authority = null;
        List<String> h = s.headers;
        for (int i = 0; i + 1 < h.size(); i += 2) {
            String name = h.get(i);
            String value = h.get(i + 1);
            if (":method".equals(name)) {
                method = value;
            } else if (":path".equals(name)) {
                path = value;
            } else if (":authority".equals(name)) {
                authority = value;
            } else if (name.charAt(0) != ':') {
                Object existing = headers.get(name);
                if (existing == null) {
                    headers.put(name, value);
                } else {
                    // Combined as the native twin combines them: cookies on "; ".
                    String separator = "cookie".equals(name) ? "; " : ",";
                    headers.put(name, String.valueOf(existing) + separator + value);
                }
            }
        }
        byte[] body = null;
        if (!s.streaming) {
            body = s.inbound.toByteArray();
            s.inbound.reset();
        }
        return new Stream(s.id, method, path, authority, headers, body, s.streaming);
    }

    private static List<String> responseHeaders(int status, String contentType, List extraHeaders) {
        List<String> out = new ArrayList<String>();
        out.add(":status");
        out.add(String.valueOf(status));
        if (contentType != null) {
            out.add("content-type");
            out.add(contentType);
        }
        addLines(out, extraHeaders);
        return out;
    }

    private static void addLines(List<String> out, List lines) {
        if (lines == null) {
            return;
        }
        for (Object entry : lines) {
            String line = String.valueOf(entry);
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String name = asciiLower(line.substring(0, colon).trim());
            String value = line.substring(colon + 1).trim();
            if (!"connection".equals(name) && !"transfer-encoding".equals(name)
                    && !"keep-alive".equals(name) && !"upgrade".equals(name)) {
                out.add(name);
                out.add(value);
            }
        }
    }

    private static String asciiLower(String s) {
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                if (b == null) {
                    b = new StringBuilder(s);
                }
                b.setCharAt(i, (char) (c + 32));
            }
        }
        return b == null ? s : b.toString();
    }

    public boolean respond(int streamId, int status, String contentType, List extraHeaders,
            byte[] body) throws IOException {
        boolean empty = body == null || body.length == 0;
        connection.sendHeaders(streamId, responseHeaders(status, contentType, extraHeaders), empty);
        if (!empty) {
            connection.sendData(streamId, body, 0, body.length, true);
        }
        return true;
    }

    /// As [#respond], with the body read from a descriptor. The descriptor is
    /// owned from here and closed, as the native twin closes it.
    public boolean respondFile(int streamId, int status, String contentType, List extraHeaders,
            int fd, long offset, long length) throws IOException {
        try {
            if (length > Integer.MAX_VALUE - 16) {
                throw new IOException("file too large for an HTTP/2 response here");
            }
            byte[] data = new byte[(int) length];
            int done = 0;
            while (done < data.length) {
                int n = FileIo.pread(fd, data, done, data.length - done, offset + done);
                if (n <= 0) {
                    throw new IOException("short read from a file response");
                }
                done += n;
            }
            return respond(streamId, status, contentType, extraHeaders, data);
        } finally {
            FileIo.close(fd);
        }
    }

    /// No descriptor ceiling on this arm.
    ///
    /// @param limit ignored
    public static void setMaxFileBodies(int limit) {
        // Nothing to bound: files are read into memory and closed at once.
    }

    /// @param limit the buffered body limit
    /// @param spoolThreshold ignored: nothing is spooled here
    /// @param dir ignored
    public static void setBodyLimits(long limit, int spoolThreshold, String dir) {
        maxBodyBytes = limit;
    }

    /// @param limit ignored: [#setBodyLimits] sets the one limit this arm has
    public static void setMaxBodyBytes(long limit) {
        // The spool limit above is the effective one on this arm.
    }

    public boolean respondStream(int streamId, int status, String contentType, List headers)
            throws IOException {
        connection.sendHeaders(streamId, responseHeaders(status, contentType, headers), false);
        return true;
    }

    public void streamChunk(int streamId, byte[] bytes, int length, boolean end) throws IOException {
        if (length > 16384 || connection.pending(streamId) < 0) {
            throw new IOException("HTTP/2 streamed response closed or not drained");
        }
        connection.sendData(streamId, bytes, 0, length, end);
    }

    /// Ends a stream started with [#respondStream] with trailers, after the data
    /// already queued.
    ///
    /// @param streamId the stream
    /// @param trailers `name: value` lines
    /// @throws IOException when the stream is gone
    public void streamEnd(int streamId, List trailers) throws IOException {
        if (connection.pending(streamId) < 0) {
            throw new IOException("HTTP/2 stream " + streamId + " is closed");
        }
        List<String> t = new ArrayList<String>();
        addLines(t, trailers);
        connection.sendTrailers(streamId, t);
    }

    /// The request-body bytes of a streaming request received since the last
    /// call, or null when none are buffered. Never blocks.
    ///
    /// @param streamId the stream
    /// @return the bytes or null
    public byte[] takeData(int streamId) {
        return connection.takeData(streamId);
    }

    /// 0 while the peer may still send, 1 once it ended its side (data may still
    /// be buffered), -1 when the stream was reset or is gone.
    ///
    /// @param streamId the stream
    /// @return the state
    public int remoteState(int streamId) {
        H2Connection.Stream s = connection.stream(streamId);
        if (s == null || s.reset) {
            return -1;
        }
        return s.remoteEnded ? 1 : 0;
    }

    public void resetStream(int streamId) throws IOException {
        connection.reset(streamId);
    }

    public void refuseStream(int streamId) throws IOException {
        connection.refuse(streamId);
    }

    public int streamPending(int streamId) {
        return connection.pending(streamId);
    }

    public byte[] drain() throws IOException {
        return connection.drain();
    }

    public boolean isAlive() {
        return !connection.isDead();
    }

    public int[] closedStreams() {
        return connection.closedStreams();
    }

    public boolean hasOpenStreams() {
        return connection.hasOpenStreams();
    }

    public long pendingBodyBytes() {
        return 0;
    }

    public static int pendingBodyFiles() {
        return 0;
    }

    public static long pendingBodyBytesAll() {
        return 0;
    }

    public void close() {
        connection.shutdown();
    }
}
