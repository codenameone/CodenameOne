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

import com.codename1.impl.backend.GrpcCallTransport;
import com.codename1.io.grpc.ProtoCodec;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/// A gRPC client: calls the methods of a server over HTTP/2.
///
/// ```java
/// GrpcChannel channel = GrpcChannel.forTarget("http://inventory:50051")
///         .withMetadata("authorization", "Bearer " + token)
///         .withDeadlineMillis(2000);
/// Stock stock = channel.unary("/shop.Inventory/Get", ItemCodec.INSTANCE,
///         StockCodec.INSTANCE, item);
/// ```
///
/// `http://` is cleartext HTTP/2 with prior knowledge, as gRPC servers listen;
/// `https://` negotiates `h2` over TLS. Every call has a connection of its own
/// and is closed when it ends, so a channel holds nothing and needs no closing.
///
/// A non-`OK` status is thrown as a [GrpcException]; a call that never reached
/// the server is `UNAVAILABLE`. Generated `@GrpcClient` stubs call these methods.
///
/// A [Call] is driven from one thread: a bidirectional call sends, then reads,
/// in whatever interleaving the protocol between the two programs needs. A
/// server that waits for more requests before it answers, while the client
/// waits for an answer, deadlocks the way it would with any blocking client.
public final class GrpcChannel {
    private final String target;
    private final List<String> metadata;
    private final long deadlineMillis;
    private final int connectTimeoutMillis;
    private final boolean gzip;
    private final int maxMessage;

    private GrpcChannel(String target, List<String> metadata, long deadlineMillis,
            int connectTimeoutMillis, boolean gzip, int maxMessage) {
        this.target = target;
        this.metadata = metadata;
        this.deadlineMillis = deadlineMillis;
        this.connectTimeoutMillis = connectTimeoutMillis;
        this.gzip = gzip;
        this.maxMessage = maxMessage;
    }

    /// @param target `http://host:port` or `https://host:port`, no path
    /// @return a channel to it
    public static GrpcChannel forTarget(String target) {
        String t = target;
        while (t.endsWith("/")) {
            t = t.substring(0, t.length() - 1);
        }
        return new GrpcChannel(t, new ArrayList<String>(), -1, 10000, false,
                GrpcFrames.DEFAULT_MAX_MESSAGE);
    }

    /// A channel that also sends this metadata on every call.
    ///
    /// @param name lower-case header name; a `-bin` name takes base64 text
    /// @param value the value
    /// @return the new channel
    public GrpcChannel withMetadata(String name, String value) {
        List<String> m = new ArrayList<String>(metadata);
        m.add(name + ": " + value);
        return new GrpcChannel(target, m, deadlineMillis, connectTimeoutMillis, gzip, maxMessage);
    }

    /// A channel whose calls each have this deadline, sent as `grpc-timeout`.
    ///
    /// @param millis the deadline from the start of each call; negative for none
    /// @return the new channel
    public GrpcChannel withDeadlineMillis(long millis) {
        return new GrpcChannel(target, metadata, millis, connectTimeoutMillis, gzip, maxMessage);
    }

    /// @param millis the connect timeout
    /// @return the new channel
    public GrpcChannel withConnectTimeoutMillis(int millis) {
        return new GrpcChannel(target, metadata, deadlineMillis, millis, gzip, maxMessage);
    }

    /// A channel that gzips its request messages. Only for servers known to
    /// accept `grpc-encoding: gzip`; responses are accepted gzipped regardless.
    ///
    /// @param on whether to compress
    /// @return the new channel
    public GrpcChannel withGzip(boolean on) {
        return new GrpcChannel(target, metadata, deadlineMillis, connectTimeoutMillis, on, maxMessage);
    }

    /// @param bytes the largest response message accepted
    /// @return the new channel
    public GrpcChannel withMaxMessageSize(int bytes) {
        return new GrpcChannel(target, metadata, deadlineMillis, connectTimeoutMillis, gzip, bytes);
    }

    /// @return the target
    public String getTarget() {
        return target;
    }

    // ------------------------------------------------------------ the four shapes

    /// One request, one response.
    ///
    /// @param <Q> request type
    /// @param <R> response type
    /// @param method `/package.Service/Method`
    /// @param requestCodec the request codec
    /// @param responseCodec the response codec
    /// @param request the request
    /// @return the response
    public <Q, R> R unary(String method, ProtoCodec<Q> requestCodec, ProtoCodec<R> responseCodec,
            Q request) {
        Call<Q, R> call = start(method, requestCodec, responseCodec);
        try {
            call.send(request);
            call.complete();
            return call.single();
        } finally {
            call.close();
        }
    }

    /// A unary call whose messages are already encoded: the request bytes go out
    /// as they are and the response comes back undecoded. For payloads built by
    /// hand, such as OTLP's export requests.
    ///
    /// @param method `/package.Service/Method`
    /// @param request the encoded request message
    /// @return the encoded response message
    public byte[] unary(String method, byte[] request) {
        Call<Object, Object> call = start(method, null, null);
        try {
            call.sendEncoded(request);
            call.complete();
            if (!call.hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the server sent no response message");
            }
            byte[] response = call.queued.remove(0);
            if (call.hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the server sent more than one response");
            }
            return response;
        } finally {
            call.close();
        }
    }

    /// One request, a stream of responses, read as they arrive. The iterator
    /// throws a [GrpcException] where the stream fails; read it to its end or
    /// [Call#close] it.
    ///
    /// @param <Q> request type
    /// @param <R> response type
    /// @param method `/package.Service/Method`
    /// @param requestCodec the request codec
    /// @param responseCodec the response codec
    /// @param request the request
    /// @return the responses
    public <Q, R> Call<Q, R> serverStreaming(String method, ProtoCodec<Q> requestCodec,
            ProtoCodec<R> responseCodec, Q request) {
        Call<Q, R> call = start(method, requestCodec, responseCodec);
        try {
            call.send(request);
            call.complete();
            return call;
        } catch (RuntimeException e) {
            call.close();
            throw e;
        }
    }

    /// A stream of requests, one response.
    ///
    /// @param <Q> request type
    /// @param <R> response type
    /// @param method `/package.Service/Method`
    /// @param requestCodec the request codec
    /// @param responseCodec the response codec
    /// @param requests the requests, sent in order
    /// @return the response
    public <Q, R> R clientStreaming(String method, ProtoCodec<Q> requestCodec,
            ProtoCodec<R> responseCodec, Iterator<Q> requests) {
        Call<Q, R> call = start(method, requestCodec, responseCodec);
        try {
            while (requests.hasNext()) {
                call.send(requests.next());
            }
            call.complete();
            return call.single();
        } finally {
            call.close();
        }
    }

    /// Streams both ways: send with [Call#send], end with [Call#complete],
    /// read with the iterator, and close it in a finally.
    ///
    /// @param <Q> request type
    /// @param <R> response type
    /// @param method `/package.Service/Method`
    /// @param requestCodec the request codec
    /// @param responseCodec the response codec
    /// @return the call
    public <Q, R> Call<Q, R> bidiStreaming(String method, ProtoCodec<Q> requestCodec,
            ProtoCodec<R> responseCodec) {
        return start(method, requestCodec, responseCodec);
    }

    private <Q, R> Call<Q, R> start(String method, ProtoCodec<Q> requestCodec,
            ProtoCodec<R> responseCodec) {
        List<String> headers = new ArrayList<String>();
        headers.add("content-type: application/grpc");
        headers.add("te: trailers");
        headers.add("grpc-accept-encoding: gzip");
        if (gzip) {
            headers.add("grpc-encoding: gzip");
        }
        if (deadlineMillis >= 0) {
            headers.add("grpc-timeout: " + GrpcMetadata.formatTimeoutMillis(deadlineMillis));
        }
        headers.addAll(metadata);
        boolean hasDeadline = deadlineMillis >= 0;
        long now = System.nanoTime();
        long span = deadlineMillis > Long.MAX_VALUE / 1000000L ? Long.MAX_VALUE : deadlineMillis * 1000000L;
        long deadline = !hasDeadline ? 0 : span > Long.MAX_VALUE - Math.max(0, now)
                ? Long.MAX_VALUE : now + span;
        try {
            return new Call<Q, R>(GrpcCallTransport.open(target + method, headers,
                    connectTimeoutMillis, Math.min(deadlineMillis, Long.MAX_VALUE / 4000000L)), requestCodec, responseCodec, gzip, maxMessage,
                    hasDeadline, deadline);
        } catch (IOException e) {
            throw new GrpcException(GrpcStatus.UNAVAILABLE, "could not reach " + target + ": "
                    + e.getMessage(), e);
        }
    }

    /// One call in progress: send requests, end them, read responses.
    ///
    /// @param <Q> request type
    /// @param <R> response type
    public static final class Call<Q, R> implements Iterator<R> {
        private final GrpcCallTransport transport;
        private final ProtoCodec<Q> requestCodec;
        private final ProtoCodec<R> responseCodec;
        private final boolean gzip;
        private final boolean hasDeadline;
        private final long deadlineNanos;
        private final GrpcFrames.Decoder decoder;
        final List<byte[]> queued = new ArrayList<byte[]>();
        private boolean ended;
        private GrpcException endedWith;
        private boolean closed;
        private Map<String, String> headers;
        private Map<String, String> trailers;

        Call(GrpcCallTransport transport, ProtoCodec<Q> requestCodec, ProtoCodec<R> responseCodec,
                boolean gzip, int maxMessage, boolean hasDeadline, long deadlineNanos) {
            this.transport = transport;
            this.requestCodec = requestCodec;
            this.responseCodec = responseCodec;
            this.gzip = gzip;
            this.hasDeadline = hasDeadline;
            this.deadlineNanos = deadlineNanos;
            this.decoder = new GrpcFrames.Decoder(maxMessage, true);
        }

        /// Sends one request message.
        ///
        /// @param request the message
        public void send(Q request) {
            byte[] frame = GrpcFrames.frame(GrpcServer.encode(requestCodec, request), gzip);
            try {
                transport.write(frame);
            } catch (IOException e) {
                throw failed(e);
            }
        }

        void sendEncoded(byte[] message) {
            try {
                transport.write(GrpcFrames.frame(message, gzip));
            } catch (IOException e) {
                throw failed(e);
            }
        }

        /// Ends the request stream.
        public void complete() {
            try {
                transport.endRequest();
            } catch (IOException e) {
                throw failed(e);
            }
        }

        /// Cancels the call when it has not ended, and releases it.
        public void close() {
            if (!closed) {
                closed = true;
                transport.close();
            }
        }

        /// @return the response headers, waiting for them
        public Map<String, String> getHeaders() {
            awaitHeaders();
            return headers;
        }

        /// @return the trailers, once the responses were read to their end;
        ///         null before
        public Map<String, String> getTrailers() {
            return trailers;
        }

        private void awaitHeaders() {
            if (headers != null) {
                return;
            }
            try {
                int status = transport.status();
                headers = transport.headers();
                String grpcStatus = headers.get("grpc-status");
                if (grpcStatus == null && status != 200) {
                    throw new GrpcException(GrpcStatus.fromHttpStatus(status),
                            "HTTP status " + status);
                }
                String type = headers.get("content-type");
                if (grpcStatus == null && !GrpcServer.isGrpc(type)) {
                    throw new GrpcException(GrpcStatus.UNKNOWN,
                            "the response is not gRPC: content-type " + type);
                }
            } catch (IOException e) {
                throw failed(e);
            }
        }

        @Override
        public boolean hasNext() {
            awaitHeaders();
            while (queued.isEmpty()) {
                if (ended) {
                    if (endedWith != null) {
                        // A caller that caught the failure and asks again must not
                        // read it as a normal end of the stream.
                        throw endedWith;
                    }
                    return false;
                }
                byte[] bytes;
                try {
                    bytes = transport.read();
                } catch (IOException e) {
                    throw failed(e);
                }
                if (bytes == null) {
                    finish();
                    return false;
                }
                queued.addAll(decoder.feed(bytes, 0, bytes.length));
            }
            return true;
        }

        @Override
        public R next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            byte[] message = queued.remove(0);
            try {
                return responseCodec.read(new com.codename1.io.grpc.ProtoReader(message));
            } catch (IOException e) {
                throw new GrpcException(GrpcStatus.INTERNAL, "could not parse a response message", e);
            } catch (RuntimeException e) {
                throw new GrpcException(GrpcStatus.INTERNAL, "could not parse a response message", e);
            }
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException();
        }

        R single() {
            if (!hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the server sent no response message");
            }
            R r = next();
            if (hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the server sent more than one response");
            }
            return r;
        }

        private void finish() {
            ended = true;
            try {
                finishChecked();
            } catch (GrpcException e) {
                endedWith = e;
                throw e;
            }
        }

        private void finishChecked() {
            try {
                trailers = transport.trailers();
            } catch (IOException e) {
                throw failed(e);
            }
            String s = trailers.get("grpc-status");
            if (s == null) {
                s = headers.get("grpc-status");
                trailers = headers;
            }
            if (s == null) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the response carried no grpc-status");
            }
            if (!decoder.isIdle()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the response ended inside a message");
            }
            int status = GrpcStatus.parse(s);
            if (status != GrpcStatus.OK) {
                String message = trailers.get("grpc-message");
                throw new GrpcException(status, message == null ? GrpcStatus.name(status)
                        : GrpcMetadata.decodeMessage(message));
            }
        }

        private GrpcException failed(IOException e) {
            close();
            if (hasDeadline && System.nanoTime() - deadlineNanos >= 0) {
                return new GrpcException(GrpcStatus.DEADLINE_EXCEEDED, "deadline exceeded", e);
            }
            return new GrpcException(GrpcStatus.UNAVAILABLE, String.valueOf(e.getMessage()), e);
        }
    }
}
