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
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/// One HTTP/2 connection, RFC 9113, in either role, with no I/O of its own.
///
/// Bytes from the socket go in through [#receive]; bytes for the socket come out
/// of [#drain]. Everything in between -- the preface, SETTINGS and their
/// acknowledgement, PING, HPACK, CONTINUATION, flow control in both directions,
/// RST_STREAM and GOAWAY -- is handled here, so the server twin (`Http2`) and the
/// client (`H2Client`) are both thin wrappers that only move bytes.
///
/// Not thread safe. The server drives one from the connection's turn; the client
/// guards one with its own lock.
///
/// What it refuses, because the native libraries refuse it and the dev loop must
/// not be kinder than production:
///
/// - A frame larger than the SETTINGS_MAX_FRAME_SIZE we advertised (FRAME_SIZE_ERROR).
/// - A HEADERS block interrupted by any frame other than its CONTINUATION.
/// - A client stream id that is even, or not larger than the last one.
/// - Uppercase header names, connection-specific headers, pseudo-headers after
///   regular ones or in trailers, and a `te` other than `trailers` (a malformed
///   request is a stream error of type PROTOCOL_ERROR, 8.1.1).
/// - DATA beyond the window we granted (FLOW_CONTROL_ERROR), and a window update
///   that overflows 2^31-1.
public final class H2Connection {
    public static final int DATA = 0;
    public static final int HEADERS = 1;
    public static final int PRIORITY = 2;
    public static final int RST_STREAM = 3;
    public static final int SETTINGS = 4;
    public static final int PUSH_PROMISE = 5;
    public static final int PING = 6;
    public static final int GOAWAY = 7;
    public static final int WINDOW_UPDATE = 8;
    public static final int CONTINUATION = 9;

    static final int FLAG_END_STREAM = 0x1;
    static final int FLAG_ACK = 0x1;
    static final int FLAG_END_HEADERS = 0x4;
    static final int FLAG_PADDED = 0x8;
    static final int FLAG_PRIORITY = 0x20;

    public static final int NO_ERROR = 0;
    public static final int PROTOCOL_ERROR = 1;
    public static final int INTERNAL_ERROR = 2;
    public static final int FLOW_CONTROL_ERROR = 3;
    public static final int STREAM_CLOSED = 5;
    public static final int FRAME_SIZE_ERROR = 6;
    public static final int REFUSED_STREAM = 7;
    public static final int CANCEL = 8;
    public static final int COMPRESSION_ERROR = 9;
    public static final int ENHANCE_YOUR_CALM = 11;

    static final byte[] PREFACE = {
        'P', 'R', 'I', ' ', '*', ' ', 'H', 'T', 'T', 'P', '/', '2', '.', '0', '\r', '\n',
        '\r', '\n', 'S', 'M', '\r', '\n', '\r', '\n'
    };

    static final int DEFAULT_FRAME_SIZE = 16384;
    static final int DEFAULT_WINDOW = 65535;
    /// The window we grant every stream and the connection: large enough that a
    /// gRPC message of the default 4 MB limit does not stall on round trips.
    static final int LOCAL_WINDOW = 1 << 20;
    static final int MAX_HEADER_LIST = 64 * 1024;
    static final int MAX_CONCURRENT = 100;

    /// One stream as this connection sees it. Fields are read by the wrappers.
    public static final class Stream {
        public final int id;
        /// The first header block: request headers on a server, response on a client.
        public List<String> headers;
        /// The trailing header block, if the peer sent one.
        public List<String> trailers;
        /// Data received and not yet taken by the application.
        public final ByteArrayOutputStream inbound = new ByteArrayOutputStream();
        /// Total data received, for the body limit.
        public long received;
        public boolean remoteEnded;
        public boolean localEnded;
        /// The stream was reset by either side; nothing more flows.
        public boolean reset;
        public int resetCode;
        /// Delivered to the application already (server: as a request).
        boolean delivered;
        boolean closedNoted;
        /// Early delivery: data reaches the application through takeData and its
        /// window is replenished only as it is taken.
        public boolean streaming;
        long sendWindow;
        long recvWindow = LOCAL_WINDOW;
        // Outbound data not yet framed, then optional trailers or end.
        final ByteArrayOutputStream outbound = new ByteArrayOutputStream();
        int outboundOffset;
        boolean endAfterData;
        List<String> trailersAfterData;

        Stream(int id, long sendWindow) {
            this.id = id;
            this.sendWindow = sendWindow;
        }

        public int pendingOutbound() {
            return outbound.size() - outboundOffset;
        }

        public boolean isClosed() {
            return reset || (remoteEnded && localEnded && pendingOutbound() == 0
                    && trailersAfterData == null && !endAfterData);
        }
    }

    private final boolean server;
    private final Hpack.Decoder decoder = new Hpack.Decoder(4096, MAX_HEADER_LIST);
    private final Hpack.Encoder encoder = new Hpack.Encoder();
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final Map<Integer, Stream> streams = new HashMap<Integer, Stream>();
    private final List<Stream> ready = new ArrayList<Stream>();
    private final List<Integer> closed = new ArrayList<Integer>();

    private byte[] in = new byte[0];
    private int inLength;
    private boolean prefaceSeen;
    private int active;
    private int lastPeerStream;
    private int nextLocalStream;
    private long connSendWindow = DEFAULT_WINDOW;
    private long connRecvWindow = DEFAULT_WINDOW;
    private int peerInitialWindow = DEFAULT_WINDOW;
    private int peerMaxFrame = DEFAULT_FRAME_SIZE;
    private int peerMaxConcurrent = Integer.MAX_VALUE;
    private boolean dead;
    private boolean goawayReceived;
    private String deathReason;
    private long maxBody = Long.MAX_VALUE;

    // A header block being assembled across CONTINUATION frames.
    private int continuationStream;
    private int continuationFlags;
    private ByteArrayOutputStream continuation;

    /// @param server true for the server role, false for the client role
    public H2Connection(boolean server) {
        this.server = server;
        this.nextLocalStream = server ? 2 : 1;
        if (!server) {
            out.write(PREFACE, 0, PREFACE.length);
        }
        // SETTINGS: ENABLE_PUSH=0, MAX_CONCURRENT_STREAMS, INITIAL_WINDOW_SIZE,
        // MAX_HEADER_LIST_SIZE. Then grow the connection window to match.
        byte[] settings = new byte[24];
        int p = 0;
        p = setting(settings, p, 2, 0);
        p = setting(settings, p, 3, MAX_CONCURRENT);
        p = setting(settings, p, 4, LOCAL_WINDOW);
        setting(settings, p, 6, MAX_HEADER_LIST);
        frame(SETTINGS, 0, 0, settings, 0, settings.length);
        windowUpdate(0, LOCAL_WINDOW - DEFAULT_WINDOW);
        connRecvWindow = LOCAL_WINDOW;
    }

    private static int setting(byte[] b, int p, int id, int value) {
        b[p] = (byte) (id >>> 8);
        b[p + 1] = (byte) id;
        b[p + 2] = (byte) (value >>> 24);
        b[p + 3] = (byte) (value >>> 16);
        b[p + 4] = (byte) (value >>> 8);
        b[p + 5] = (byte) value;
        return p + 6;
    }

    /// Bounds the body of a buffered (non-streaming) request or response.
    ///
    /// @param limit bytes; a stream over it is reset with CANCEL
    public void setMaxBody(long limit) {
        this.maxBody = limit;
    }

    public boolean isDead() {
        return dead;
    }

    public String getDeathReason() {
        return deathReason;
    }

    public boolean isGoawayReceived() {
        return goawayReceived;
    }

    public Stream stream(int id) {
        return streams.get(Integer.valueOf(id));
    }

    // =============================================================== output

    /// The bytes waiting for the socket, emptied by this call.
    ///
    /// @return the bytes, possibly empty
    public byte[] drain() {
        pump();
        byte[] b = out.toByteArray();
        out.reset();
        return b;
    }

    public boolean hasOutput() {
        pump();
        return out.size() > 0;
    }

    private void frame(int type, int flags, int stream, byte[] payload, int off, int len) {
        out.write(len >>> 16);
        out.write(len >>> 8);
        out.write(len);
        out.write(type);
        out.write(flags);
        out.write((stream >>> 24) & 0x7f);
        out.write(stream >>> 16);
        out.write(stream >>> 8);
        out.write(stream);
        if (len > 0) {
            out.write(payload, off, len);
        }
    }

    private void windowUpdate(int stream, int increment) {
        if (increment <= 0) {
            return;
        }
        byte[] b = {(byte) ((increment >>> 24) & 0x7f), (byte) (increment >>> 16),
            (byte) (increment >>> 8), (byte) increment};
        frame(WINDOW_UPDATE, 0, stream, b, 0, 4);
    }

    private void rst(Stream s, int code) {
        if (s.reset) {
            return;
        }
        s.reset = true;
        s.resetCode = code;
        byte[] b = {(byte) (code >>> 24), (byte) (code >>> 16), (byte) (code >>> 8), (byte) code};
        frame(RST_STREAM, 0, s.id, b, 0, 4);
        noteClosed(s);
    }

    private void goaway(int code, String reason) {
        if (dead) {
            return;
        }
        byte[] b = new byte[8];
        int last = lastPeerStream;
        b[0] = (byte) ((last >>> 24) & 0x7f);
        b[1] = (byte) (last >>> 16);
        b[2] = (byte) (last >>> 8);
        b[3] = (byte) last;
        b[4] = (byte) (code >>> 24);
        b[5] = (byte) (code >>> 16);
        b[6] = (byte) (code >>> 8);
        b[7] = (byte) code;
        frame(GOAWAY, 0, 0, b, 0, 8);
        dead = true;
        deathReason = reason;
    }

    /// Sends a GOAWAY with NO_ERROR. Streams already open finish; no new ones start.
    public void shutdown() {
        goaway(NO_ERROR, "shut down");
    }

    private void headerBlock(int stream, List<String> headers, boolean endStream) {
        byte[] block = encoder.encode(headers);
        int pos = 0;
        boolean first = true;
        do {
            int n = Math.min(peerMaxFrame, block.length - pos);
            boolean last = pos + n == block.length;
            int flags = (last ? FLAG_END_HEADERS : 0) | (first && endStream ? FLAG_END_STREAM : 0);
            frame(first ? HEADERS : CONTINUATION, flags, stream, block, pos, n);
            pos += n;
            first = false;
        } while (pos < block.length);
    }

    /// Sends a header block. With `endStream` the stream's local side ends.
    ///
    /// @param id the stream
    /// @param headers alternating lower-case names and values
    /// @param endStream whether this ends our side
    public void sendHeaders(int id, List<String> headers, boolean endStream) {
        Stream s = stream(id);
        if (s == null || s.reset || s.localEnded || dead) {
            return;
        }
        headerBlock(id, headers, endStream);
        if (endStream) {
            s.localEnded = true;
            if (s.isClosed()) {
                noteClosed(s);
            }
        }
    }

    /// Queues data; it is framed as the windows allow, on [#drain].
    ///
    /// @param id the stream
    /// @param data the bytes
    /// @param off offset
    /// @param len length
    /// @param endStream whether this ends our side once the data is sent
    public void sendData(int id, byte[] data, int off, int len, boolean endStream) {
        Stream s = stream(id);
        if (s == null || s.reset || s.localEnded || s.endAfterData || s.trailersAfterData != null) {
            return;
        }
        s.outbound.write(data, off, len);
        if (endStream) {
            s.endAfterData = true;
        }
    }

    /// Queues trailers after whatever data is queued; they end our side.
    ///
    /// @param id the stream
    /// @param trailers alternating names and values, no pseudo-headers
    public void sendTrailers(int id, List<String> trailers) {
        Stream s = stream(id);
        if (s == null || s.reset || s.localEnded || s.endAfterData) {
            return;
        }
        s.trailersAfterData = trailers;
    }

    /// Resets a stream with CANCEL.
    ///
    /// @param id the stream
    public void reset(int id) {
        Stream s = stream(id);
        if (s != null) {
            rst(s, CANCEL);
        }
    }

    /// Resets a stream with REFUSED_STREAM: the request was not processed and the
    /// peer may send it again.
    ///
    /// @param id the stream
    public void refuse(int id) {
        Stream s = stream(id);
        if (s != null) {
            rst(s, REFUSED_STREAM);
        }
    }

    /// Bytes queued on a stream and not yet framed; -1 once it is reset or gone.
    ///
    /// @param id the stream
    /// @return the count
    public int pending(int id) {
        Stream s = stream(id);
        if (s == null || s.reset) {
            return -1;
        }
        pump();
        return s.pendingOutbound();
    }

    private void pump() {
        Iterator<Stream> it = new ArrayList<Stream>(streams.values()).iterator();
        while (it.hasNext()) {
            Stream s = it.next();
            if (s.reset || s.closedNoted) {
                continue;
            }
            while (s.pendingOutbound() > 0) {
                long allowed = Math.min(Math.min(connSendWindow, s.sendWindow), peerMaxFrame);
                if (allowed <= 0) {
                    break;
                }
                int n = (int) Math.min(allowed, s.pendingOutbound());
                byte[] buf = s.outbound.toByteArray();
                boolean last = n == s.pendingOutbound();
                boolean end = last && s.endAfterData;
                frame(DATA, end ? FLAG_END_STREAM : 0, s.id, buf, s.outboundOffset, n);
                s.outboundOffset += n;
                connSendWindow -= n;
                s.sendWindow -= n;
                if (last) {
                    s.outbound.reset();
                    s.outboundOffset = 0;
                }
                if (end) {
                    s.endAfterData = false;
                    s.localEnded = true;
                }
            }
            if (s.pendingOutbound() == 0) {
                if (s.endAfterData) {
                    // Zero-length end, or data that was all framed earlier.
                    frame(DATA, FLAG_END_STREAM, s.id, null, 0, 0);
                    s.endAfterData = false;
                    s.localEnded = true;
                }
                if (s.trailersAfterData != null) {
                    List<String> t = s.trailersAfterData;
                    s.trailersAfterData = null;
                    headerBlock(s.id, t, true);
                    s.localEnded = true;
                }
            }
            if (s.isClosed()) {
                noteClosed(s);
            }
        }
    }

    // A closed stream stays readable -- a client still has to read the trailers
    // that closed it -- until the server reports it through closedStreams() or
    // the client calls forget().
    private void noteClosed(Stream s) {
        if (!s.closedNoted) {
            s.closedNoted = true;
            active--;
            closed.add(Integer.valueOf(s.id));
            // A stream whose request was never taken must not be served later.
            if (!s.delivered) {
                ready.remove(s);
            }
        }
    }

    /// Whether a stream is under way.
    ///
    /// @return false when the connection is idle
    public boolean hasOpenStreams() {
        return active > 0;
    }

    /// Ids of streams that closed since the last call.
    ///
    /// @return the ids
    public int[] closedStreams() {
        int[] r = new int[closed.size()];
        for (int i = 0; i < r.length; i++) {
            r[i] = closed.get(i).intValue();
            streams.remove(closed.get(i));
        }
        closed.clear();
        return r;
    }

    /// Drops a closed stream's state (client role, once its exchange is done).
    ///
    /// @param id the stream
    public void forget(int id) {
        Stream s = stream(id);
        if (s != null && !s.closedNoted) {
            rst(s, CANCEL);
        }
        streams.remove(Integer.valueOf(id));
        closed.remove(Integer.valueOf(id));
    }

    // =============================================================== client role

    /// Opens a stream (client role) with its request headers.
    ///
    /// @param headers alternating names and values, pseudo-headers first
    /// @param endStream whether the request has no body
    /// @return the stream id, or -1 when the connection cannot take another
    public int open(List<String> headers, boolean endStream) {
        if (server || dead || goawayReceived || active >= peerMaxConcurrent) {
            return -1;
        }
        int id = nextLocalStream;
        nextLocalStream += 2;
        Stream s = new Stream(id, peerInitialWindow);
        s.streaming = true;
        streams.put(Integer.valueOf(id), s);
        active++;
        headerBlock(id, headers, endStream);
        s.localEnded = endStream;
        return id;
    }

    // =============================================================== server role

    /// The next request that is ready (server role): complete, or, for a
    /// streaming request, its headers. Null when there is none.
    ///
    /// @return the stream
    public Stream nextReady() {
        while (!ready.isEmpty()) {
            Stream s = ready.remove(0);
            if (!s.reset) {
                s.delivered = true;
                return s;
            }
        }
        return null;
    }

    /// Takes a stream's buffered inbound data and replenishes the windows by as
    /// much. For a server's streaming request and for every client stream.
    ///
    /// @param id the stream
    /// @return the bytes, or null when none are buffered
    public byte[] takeData(int id) {
        Stream s = stream(id);
        if (s == null || s.inbound.size() == 0) {
            return null;
        }
        byte[] b = s.inbound.toByteArray();
        s.inbound.reset();
        if (!s.remoteEnded && !s.reset && s.streaming) {
            s.recvWindow += b.length;
            windowUpdate(id, b.length);
        }
        return b;
    }

    // =============================================================== input

    /// Feeds bytes from the socket.
    ///
    /// @param data the bytes
    /// @param off offset
    /// @param len length
    /// @return false when the connection died (a GOAWAY is queued; drain it,
    ///         then close the socket)
    public boolean receive(byte[] data, int off, int len) {
        if (dead && active == 0) {
            return false;
        }
        if (inLength + len > in.length) {
            byte[] grown = new byte[Math.max(in.length * 2, inLength + len)];
            System.arraycopy(in, 0, grown, 0, inLength);
            in = grown;
        }
        System.arraycopy(data, off, in, inLength, len);
        inLength += len;
        int pos = 0;
        try {
            if (server && !prefaceSeen) {
                int n = Math.min(inLength, PREFACE.length);
                for (int i = 0; i < n; i++) {
                    if (in[i] != PREFACE[i]) {
                        throw new H2Error(PROTOCOL_ERROR, "bad connection preface");
                    }
                }
                if (inLength < PREFACE.length) {
                    return true;
                }
                pos = PREFACE.length;
                prefaceSeen = true;
            }
            while (inLength - pos >= 9) {
                int length = ((in[pos] & 0xff) << 16) | ((in[pos + 1] & 0xff) << 8) | (in[pos + 2] & 0xff);
                if (length > DEFAULT_FRAME_SIZE) {
                    throw new H2Error(FRAME_SIZE_ERROR, "frame of " + length + " octets");
                }
                if (inLength - pos < 9 + length) {
                    break;
                }
                int type = in[pos + 3] & 0xff;
                int flags = in[pos + 4] & 0xff;
                int stream = ((in[pos + 5] & 0x7f) << 24) | ((in[pos + 6] & 0xff) << 16)
                        | ((in[pos + 7] & 0xff) << 8) | (in[pos + 8] & 0xff);
                onFrame(type, flags, stream, in, pos + 9, length);
                pos += 9 + length;
            }
        } catch (H2Error e) {
            goaway(e.code, e.getMessage());
            inLength = 0;
            return false;
        }
        System.arraycopy(in, pos, in, 0, inLength - pos);
        inLength -= pos;
        return !dead || active > 0;
    }

    static final class H2Error extends Exception {
        private static final long serialVersionUID = 1L;
        final int code;

        H2Error(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    private void onFrame(int type, int flags, int sid, byte[] b, int off, int len) throws H2Error {
        if (continuation != null && (type != CONTINUATION || sid != continuationStream)) {
            throw new H2Error(PROTOCOL_ERROR, "header block interrupted");
        }
        switch (type) {
            case DATA:
                onData(flags, sid, b, off, len);
                break;
            case HEADERS:
                onHeaders(flags, sid, b, off, len);
                break;
            case PRIORITY:
                if (sid == 0) {
                    throw new H2Error(PROTOCOL_ERROR, "PRIORITY on stream 0");
                }
                if (len != 5) {
                    Stream s = stream(sid);
                    if (s != null) {
                        rst(s, FRAME_SIZE_ERROR);
                    }
                }
                break;
            case RST_STREAM:
                onRst(sid, b, off, len);
                break;
            case SETTINGS:
                onSettings(flags, sid, b, off, len);
                break;
            case PUSH_PROMISE:
                throw new H2Error(PROTOCOL_ERROR, "PUSH_PROMISE with push disabled");
            case PING:
                if (sid != 0) {
                    throw new H2Error(PROTOCOL_ERROR, "PING on a stream");
                }
                if (len != 8) {
                    throw new H2Error(FRAME_SIZE_ERROR, "PING of " + len);
                }
                if ((flags & FLAG_ACK) == 0) {
                    frame(PING, FLAG_ACK, 0, b, off, 8);
                }
                break;
            case GOAWAY:
                if (sid != 0) {
                    throw new H2Error(PROTOCOL_ERROR, "GOAWAY on a stream");
                }
                goawayReceived = true;
                break;
            case WINDOW_UPDATE:
                onWindowUpdate(sid, b, off, len);
                break;
            case CONTINUATION:
                if (continuation == null) {
                    throw new H2Error(PROTOCOL_ERROR, "CONTINUATION without HEADERS");
                }
                continuation.write(b, off, len);
                if (continuation.size() > MAX_HEADER_LIST * 2) {
                    throw new H2Error(ENHANCE_YOUR_CALM, "header block too large");
                }
                if ((flags & FLAG_END_HEADERS) != 0) {
                    byte[] block = continuation.toByteArray();
                    continuation = null;
                    headerBlockDone(continuationStream, continuationFlags, block, 0, block.length);
                }
                break;
            default:
                // Unknown frame types are ignored (5.5).
                break;
        }
    }

    private void onSettings(int flags, int sid, byte[] b, int off, int len) throws H2Error {
        if (sid != 0) {
            throw new H2Error(PROTOCOL_ERROR, "SETTINGS on a stream");
        }
        if ((flags & FLAG_ACK) != 0) {
            if (len != 0) {
                throw new H2Error(FRAME_SIZE_ERROR, "SETTINGS ack with a payload");
            }
            return;
        }
        if (len % 6 != 0) {
            throw new H2Error(FRAME_SIZE_ERROR, "SETTINGS of " + len);
        }
        for (int p = off; p < off + len; p += 6) {
            int id = ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
            long value = ((long) (b[p + 2] & 0xff) << 24) | ((b[p + 3] & 0xff) << 16)
                    | ((b[p + 4] & 0xff) << 8) | (b[p + 5] & 0xff);
            switch (id) {
                case 1:
                    encoder.peerTableSizeChanged();
                    break;
                case 2:
                    if (value > 1 || (!server && value != 0)) {
                        throw new H2Error(PROTOCOL_ERROR, "bad ENABLE_PUSH");
                    }
                    break;
                case 3:
                    peerMaxConcurrent = (int) Math.min(value, Integer.MAX_VALUE);
                    break;
                case 4:
                    if (value > 0x7fffffffL) {
                        throw new H2Error(FLOW_CONTROL_ERROR, "INITIAL_WINDOW_SIZE too large");
                    }
                    long delta = value - peerInitialWindow;
                    peerInitialWindow = (int) value;
                    for (Stream s : streams.values()) {
                        s.sendWindow += delta;
                        if (s.sendWindow > 0x7fffffffL) {
                            throw new H2Error(FLOW_CONTROL_ERROR, "window overflow");
                        }
                    }
                    break;
                case 5:
                    if (value < DEFAULT_FRAME_SIZE || value > 16777215) {
                        throw new H2Error(PROTOCOL_ERROR, "bad MAX_FRAME_SIZE");
                    }
                    peerMaxFrame = (int) value;
                    break;
                default:
                    break;
            }
        }
        frame(SETTINGS, FLAG_ACK, 0, null, 0, 0);
    }

    private void onWindowUpdate(int sid, byte[] b, int off, int len) throws H2Error {
        if (len != 4) {
            throw new H2Error(FRAME_SIZE_ERROR, "WINDOW_UPDATE of " + len);
        }
        int inc = ((b[off] & 0x7f) << 24) | ((b[off + 1] & 0xff) << 16)
                | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
        if (sid == 0) {
            if (inc == 0) {
                throw new H2Error(PROTOCOL_ERROR, "zero WINDOW_UPDATE");
            }
            connSendWindow += inc;
            if (connSendWindow > 0x7fffffffL) {
                throw new H2Error(FLOW_CONTROL_ERROR, "connection window overflow");
            }
            return;
        }
        Stream s = stream(sid);
        if (s == null) {
            return;
        }
        if (inc == 0) {
            rst(s, PROTOCOL_ERROR);
            return;
        }
        s.sendWindow += inc;
        if (s.sendWindow > 0x7fffffffL) {
            rst(s, FLOW_CONTROL_ERROR);
        }
    }

    private void onRst(int sid, byte[] b, int off, int len) throws H2Error {
        if (sid == 0) {
            throw new H2Error(PROTOCOL_ERROR, "RST_STREAM on stream 0");
        }
        if (len != 4) {
            throw new H2Error(FRAME_SIZE_ERROR, "RST_STREAM of " + len);
        }
        if (server && sid > lastPeerStream) {
            throw new H2Error(PROTOCOL_ERROR, "RST_STREAM on an idle stream");
        }
        Stream s = stream(sid);
        if (s != null) {
            s.reset = true;
            s.resetCode = ((b[off] & 0xff) << 24) | ((b[off + 1] & 0xff) << 16)
                    | ((b[off + 2] & 0xff) << 8) | (b[off + 3] & 0xff);
            noteClosed(s);
        }
    }

    private int unpad(int flags, byte[] b, int off, int len) throws H2Error {
        if ((flags & FLAG_PADDED) == 0) {
            return 0;
        }
        if (len < 1) {
            throw new H2Error(PROTOCOL_ERROR, "padded frame without a pad length");
        }
        int pad = b[off] & 0xff;
        if (pad >= len) {
            throw new H2Error(PROTOCOL_ERROR, "padding longer than the frame");
        }
        return pad;
    }

    private void onData(int flags, int sid, byte[] b, int off, int len) throws H2Error {
        if (sid == 0) {
            throw new H2Error(PROTOCOL_ERROR, "DATA on stream 0");
        }
        // Flow control counts the whole frame, padding included.
        connRecvWindow -= len;
        if (connRecvWindow < 0) {
            throw new H2Error(FLOW_CONTROL_ERROR, "connection window exceeded");
        }
        // The connection window is replenished at once: per-stream windows are
        // the backpressure, and a slow stream must not stall the others.
        if (len > 0) {
            connRecvWindow += len;
            windowUpdate(0, len);
        }
        Stream s = stream(sid);
        if (s == null) {
            if (isIdle(sid)) {
                throw new H2Error(PROTOCOL_ERROR, "DATA on an idle stream");
            }
            // Closed: the frame still counted against the connection, and is dropped.
            return;
        }
        if (s.reset || s.closedNoted) {
            return;
        }
        if (s.remoteEnded || s.headers == null) {
            rst(s, STREAM_CLOSED);
            return;
        }
        s.recvWindow -= len;
        if (s.recvWindow < 0) {
            rst(s, FLOW_CONTROL_ERROR);
            return;
        }
        int pad = unpad(flags, b, off, len);
        int start = off + ((flags & FLAG_PADDED) != 0 ? 1 : 0);
        int dataLen = len - pad - ((flags & FLAG_PADDED) != 0 ? 1 : 0);
        s.inbound.write(b, start, dataLen);
        s.received += dataLen;
        if (!s.streaming) {
            if (s.received > maxBody) {
                rst(s, CANCEL);
                return;
            }
            // Buffered whole: the limit is the backpressure, so grant it back now.
            if (len > 0 && (flags & FLAG_END_STREAM) == 0) {
                s.recvWindow += len;
                windowUpdate(sid, len);
            }
        } else if (s.inbound.size() > maxStreamingBuffer()) {
            rst(s, ENHANCE_YOUR_CALM);
            return;
        } else if (pad > 0 || (flags & FLAG_PADDED) != 0) {
            // Padding is never "taken", so give its share of the window back here.
            int padShare = len - dataLen;
            s.recvWindow += padShare;
            windowUpdate(sid, padShare);
        }
        if ((flags & FLAG_END_STREAM) != 0) {
            remoteEnd(s);
        }
    }

    private static int maxStreamingBuffer() {
        return LOCAL_WINDOW + 16 * 1024 * 1024;
    }

    private boolean isIdle(int sid) {
        boolean peerInitiated = server ? (sid & 1) == 1 : (sid & 1) == 0;
        if (peerInitiated) {
            return sid > lastPeerStream;
        }
        return sid >= nextLocalStream;
    }

    private void remoteEnd(Stream s) {
        s.remoteEnded = true;
        if (server && !s.streaming && !s.delivered && !ready.contains(s)) {
            ready.add(s);
        }
        if (s.isClosed()) {
            noteClosed(s);
        }
    }

    private void onHeaders(int flags, int sid, byte[] b, int off, int len) throws H2Error {
        if (sid == 0) {
            throw new H2Error(PROTOCOL_ERROR, "HEADERS on stream 0");
        }
        int pad = unpad(flags, b, off, len);
        int start = off + ((flags & FLAG_PADDED) != 0 ? 1 : 0);
        int end = off + len - pad;
        if ((flags & FLAG_PRIORITY) != 0) {
            start += 5;
        }
        if (start > end) {
            throw new H2Error(FRAME_SIZE_ERROR, "HEADERS too short");
        }
        if ((flags & FLAG_END_HEADERS) != 0) {
            headerBlockDone(sid, flags, b, start, end - start);
        } else {
            continuation = new ByteArrayOutputStream();
            continuation.write(b, start, end - start);
            continuationStream = sid;
            continuationFlags = flags;
        }
    }

    private void headerBlockDone(int sid, int flags, byte[] block, int off, int len) throws H2Error {
        List<String> headers;
        boolean tooLarge = false;
        try {
            headers = decoder.decode(block, off, len);
        } catch (Hpack.CompressionException e) {
            H2Error err = new H2Error(COMPRESSION_ERROR, e.getMessage());
            err.initCause(e);
            throw err;
        } catch (Hpack.HeaderListTooLargeException e) {
            headers = null;
            tooLarge = true;
        }
        boolean endStream = (flags & FLAG_END_STREAM) != 0;
        Stream s = stream(sid);
        if (s == null) {
            if (!server) {
                // A response for a stream we no longer track (reset by us): ignore.
                if (isIdle(sid)) {
                    throw new H2Error(PROTOCOL_ERROR, "HEADERS on an idle stream");
                }
                return;
            }
            if ((sid & 1) == 0) {
                throw new H2Error(PROTOCOL_ERROR, "even client stream id");
            }
            if (sid <= lastPeerStream) {
                throw new H2Error(STREAM_CLOSED, "HEADERS on a closed stream");
            }
            lastPeerStream = sid;
            s = new Stream(sid, peerInitialWindow);
            if (dead) {
                // After our GOAWAY no new stream is processed.
                return;
            }
            streams.put(Integer.valueOf(sid), s);
            active++;
            if (active > MAX_CONCURRENT) {
                rst(s, REFUSED_STREAM);
                return;
            }
            if (tooLarge) {
                rst(s, ENHANCE_YOUR_CALM);
                return;
            }
            String problem = validateRequest(headers);
            if (problem != null) {
                rst(s, PROTOCOL_ERROR);
                return;
            }
            s.headers = headers;
            s.streaming = isGrpc(headers);
            if (s.streaming) {
                ready.add(s);
            }
            if (endStream) {
                remoteEnd(s);
            }
            return;
        }
        if (s.reset || s.closedNoted) {
            return;
        }
        if (s.remoteEnded) {
            rst(s, STREAM_CLOSED);
            return;
        }
        if (tooLarge) {
            rst(s, ENHANCE_YOUR_CALM);
            return;
        }
        if (s.headers == null) {
            // Client: the response headers. 1xx informational blocks are skipped.
            String status = value(headers, ":status");
            if (status == null) {
                rst(s, PROTOCOL_ERROR);
                return;
            }
            if (status.length() == 3 && status.charAt(0) == '1') {
                return;
            }
            s.headers = headers;
        } else {
            // Trailers: must end the stream and carry no pseudo-header.
            if (!endStream) {
                rst(s, PROTOCOL_ERROR);
                return;
            }
            for (int i = 0; i < headers.size(); i += 2) {
                if (headers.get(i).startsWith(":")) {
                    rst(s, PROTOCOL_ERROR);
                    return;
                }
            }
            s.trailers = headers;
        }
        if (endStream) {
            remoteEnd(s);
        }
    }

    private static boolean isGrpc(List<String> headers) {
        String type = value(headers, "content-type");
        return type != null && type.regionMatches(true, 0, "application/grpc", 0, 16);
    }

    /// The value of the first header with that (lower-case) name, or null.
    ///
    /// @param headers alternating names and values
    /// @param name the name
    /// @return the value
    public static String value(List<String> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (int i = 0; i + 1 < headers.size(); i += 2) {
            if (headers.get(i).equals(name)) {
                return headers.get(i + 1);
            }
        }
        return null;
    }

    static String validateRequest(List<String> headers) {
        boolean regularSeen = false;
        String method = null;
        String path = null;
        String scheme = null;
        for (int i = 0; i + 1 < headers.size(); i += 2) {
            String name = headers.get(i);
            String v = headers.get(i + 1);
            if (name.length() == 0) {
                return "empty header name";
            }
            for (int k = 0; k < name.length(); k++) {
                char c = name.charAt(k);
                if (c >= 'A' && c <= 'Z') {
                    return "uppercase header name";
                }
            }
            if (name.charAt(0) == ':') {
                if (regularSeen) {
                    return "pseudo-header after a regular header";
                }
                if (":method".equals(name)) {
                    if (method != null) {
                        return "repeated :method";
                    }
                    method = v;
                } else if (":path".equals(name)) {
                    if (path != null) {
                        return "repeated :path";
                    }
                    path = v;
                } else if (":scheme".equals(name)) {
                    if (scheme != null) {
                        return "repeated :scheme";
                    }
                    scheme = v;
                } else if (!":authority".equals(name)) {
                    return "unknown pseudo-header";
                }
            } else {
                regularSeen = true;
                if ("connection".equals(name) || "keep-alive".equals(name)
                        || "proxy-connection".equals(name) || "transfer-encoding".equals(name)
                        || "upgrade".equals(name)) {
                    return "connection-specific header";
                }
                if ("te".equals(name) && !"trailers".equals(v)) {
                    return "te other than trailers";
                }
            }
        }
        if (method == null) {
            return "no :method";
        }
        if ("CONNECT".equals(method)) {
            return null;
        }
        if (scheme == null || path == null || path.length() == 0) {
            return "missing :scheme or :path";
        }
        return null;
    }
}
