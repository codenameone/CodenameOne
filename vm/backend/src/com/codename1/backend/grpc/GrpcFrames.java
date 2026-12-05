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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/// The gRPC length-prefixed message framing: every message on a gRPC stream is
/// one byte of flags (bit 0 set when the message is compressed), a four-byte
/// big-endian length, and that many bytes of payload.
///
/// HTTP/2 DATA frames and gRPC messages are unrelated: one DATA frame may hold
/// several messages, and one message may span many DATA frames. [Decoder] is
/// fed whatever arrived and hands back the messages that are complete, which is
/// the only correct way to read a stream.
///
/// Rules a decoder must keep, and why:
///
/// - The length is checked against a ceiling **before** anything is allocated.
///   Four bytes from the peer would otherwise be a 2 GB allocation on demand.
/// - A compressed flag with no negotiated encoding is a protocol error
///   (`INTERNAL`), never a guess at the codec.
/// - Any flag bit other than bit 0 is reserved; a set one is an error too.
/// - A gzip message is bounded by the same ceiling after inflation, or a small
///   message becomes a decompression bomb.
public final class GrpcFrames {
    /// The prefix in front of every message.
    public static final int PREFIX_LENGTH = 5;

    /// The default largest message accepted, as in grpc-java and grpc-go: 4 MB.
    public static final int DEFAULT_MAX_MESSAGE = 4 * 1024 * 1024;

    private GrpcFrames() {
    }

    /// Frames one message, uncompressed.
    ///
    /// @param message the serialized message
    /// @return prefix and payload
    public static byte[] frame(byte[] message) {
        return frame(message, false);
    }

    /// Frames one message, gzip-compressed when asked.
    ///
    /// @param message the serialized message
    /// @param gzip whether to compress it (only when the peer accepts gzip)
    /// @return prefix and payload
    public static byte[] frame(byte[] message, boolean gzip) {
        byte[] payload = message;
        if (gzip) {
            payload = gzip(message);
        }
        byte[] out = new byte[PREFIX_LENGTH + payload.length];
        out[0] = (byte) (gzip ? 1 : 0);
        writeLength(out, 1, payload.length);
        System.arraycopy(payload, 0, out, PREFIX_LENGTH, payload.length);
        return out;
    }

    static void writeLength(byte[] out, int offset, int length) {
        out[offset] = (byte) (length >>> 24);
        out[offset + 1] = (byte) (length >>> 16);
        out[offset + 2] = (byte) (length >>> 8);
        out[offset + 3] = (byte) length;
    }

    static byte[] gzip(byte[] data) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(data.length / 2 + 32);
            GZIPOutputStream out = new GZIPOutputStream(bytes);
            out.write(data);
            out.close();
            return bytes.toByteArray();
        } catch (IOException e) {
            // Writing to memory cannot fail; this is a programming error.
            throw new GrpcException(GrpcStatus.INTERNAL, "gzip failed", e);
        }
    }

    static byte[] gunzip(byte[] data, int max) {
        try {
            GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data));
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(max, data.length * 4 + 64));
            byte[] buffer = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buffer, 0, buffer.length)) > 0) {
                total += n;
                if (total > max) {
                    throw new GrpcException(GrpcStatus.RESOURCE_EXHAUSTED,
                            "decompressed message larger than " + max + " bytes");
                }
                out.write(buffer, 0, n);
            }
            in.close();
            return out.toByteArray();
        } catch (IOException e) {
            throw new GrpcException(GrpcStatus.INTERNAL, "corrupt gzip message", e);
        }
    }

    /// Reassembles messages from bytes as they arrive. Not thread safe; one per
    /// stream direction.
    public static final class Decoder {
        private final int maxMessage;
        private final boolean gzipAccepted;
        private final byte[] prefix = new byte[PREFIX_LENGTH];
        private int prefixFill;
        private byte[] body;
        private int bodyFill;
        private boolean compressed;

        /// @param maxMessage the largest message accepted, compressed or not
        /// @param gzipAccepted whether the peer declared `grpc-encoding: gzip`
        public Decoder(int maxMessage, boolean gzipAccepted) {
            this.maxMessage = maxMessage;
            this.gzipAccepted = gzipAccepted;
        }

        /// Feeds bytes and returns every message they completed, in order.
        ///
        /// @param data the bytes
        /// @param offset where they start
        /// @param length how many
        /// @return the completed messages, possibly empty, never null
        /// @throws GrpcException on a malformed or oversized message
        public List<byte[]> feed(byte[] data, int offset, int length) {
            List<byte[]> out = new ArrayList<byte[]>();
            int pos = offset;
            int end = offset + length;
            while (pos < end) {
                if (body == null) {
                    int take = Math.min(PREFIX_LENGTH - prefixFill, end - pos);
                    System.arraycopy(data, pos, prefix, prefixFill, take);
                    prefixFill += take;
                    pos += take;
                    if (prefixFill < PREFIX_LENGTH) {
                        break;
                    }
                    startBody();
                    if (body.length == 0) {
                        out.add(finish());
                    }
                    continue;
                }
                int take = Math.min(body.length - bodyFill, end - pos);
                System.arraycopy(data, pos, body, bodyFill, take);
                bodyFill += take;
                pos += take;
                if (bodyFill == body.length) {
                    out.add(finish());
                }
            }
            return out;
        }

        /// Whether the stream ended cleanly between messages. A stream that ends
        /// halfway through one lost data, and the caller must say so.
        ///
        /// @return true when no partial message is buffered
        public boolean isIdle() {
            return body == null && prefixFill == 0;
        }

        private void startBody() {
            int flags = prefix[0] & 0xff;
            if ((flags & ~1) != 0) {
                throw new GrpcException(GrpcStatus.INTERNAL, "reserved message flag set: " + flags);
            }
            compressed = flags == 1;
            if (compressed && !gzipAccepted) {
                throw new GrpcException(GrpcStatus.INTERNAL,
                        "compressed message without a negotiated grpc-encoding");
            }
            long len = ((long) (prefix[1] & 0xff) << 24) | ((prefix[2] & 0xff) << 16)
                    | ((prefix[3] & 0xff) << 8) | (prefix[4] & 0xff);
            if (len > maxMessage) {
                throw new GrpcException(GrpcStatus.RESOURCE_EXHAUSTED,
                        "message of " + len + " bytes exceeds the limit of " + maxMessage);
            }
            body = new byte[(int) len];
            bodyFill = 0;
        }

        private byte[] finish() {
            byte[] message = body;
            body = null;
            prefixFill = 0;
            if (compressed) {
                return gunzip(message, maxMessage);
            }
            return message;
        }
    }
}
