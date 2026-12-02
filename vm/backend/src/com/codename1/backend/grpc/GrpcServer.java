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

import com.codename1.backend.HttpServer;
import com.codename1.backend.log.Logger;
import com.codename1.io.grpc.ProtoCodec;
import com.codename1.io.grpc.ProtoReader;
import com.codename1.io.grpc.ProtoWriter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/// Serves gRPC: native gRPC over HTTP/2, and gRPC-Web over HTTP/1.1 or HTTP/2
/// for browsers and for the Codename One client's `GrpcWeb`.
///
/// The build creates one from the module's `@GrpcService` beans and the HTTP
/// server routes every `application/grpc*` request on an HTTP/2 stream to it.
/// It is also an ordinary [HttpServer.Handler], which is how gRPC-Web reaches it
/// over HTTP/1.1.
///
/// Rules it keeps, each of which a real client depends on:
///
/// - The answer is always HTTP 200 with the outcome in `grpc-status`; a call that
///   fails before its first message is a "trailers-only" response.
/// - An unknown method is `UNIMPLEMENTED`, a `grpc-encoding` other than
///   `identity` or `gzip` is `UNIMPLEMENTED` with the accepted encodings named.
/// - A unary or server streaming call that sends no request, or more than one,
///   is `INTERNAL`, as in grpc-java.
/// - The `grpc-timeout` deadline is checked before the handler runs, before each
///   response message and after the handler returns. A handler blocked in its
///   own code is not interrupted; [GrpcContext#isDeadlineExceeded] lets it stop.
/// - An exception that is not a [GrpcException] is logged here and reported as
///   `UNKNOWN` with no message, so an internal error text never reaches a peer.
///
/// Not supported: `application/grpc-web-text` (base64 framing), and server
/// reflection. Calls on one HTTP/2 connection are served one at a time, in the
/// connection's turn, as the server serves every HTTP/2 request; a client that
/// wants concurrent streaming calls opens more connections.
public final class GrpcServer implements HttpServer.Handler {
    private static final Logger LOG = Logger.getLogger(GrpcServer.class);
    private static final String GRPC = "application/grpc";
    private static final String GRPC_WEB = "application/grpc-web";
    private static final String GRPC_WEB_PROTO = "application/grpc-web+proto";
    private static final Object END = new Object();

    private final Map<String, GrpcMethod> methods = new HashMap<String, GrpcMethod>();
    private int maxMessage = GrpcFrames.DEFAULT_MAX_MESSAGE;

    /// Adds a method. A second method on the same path replaces the first.
    ///
    /// @param method the method
    /// @return this
    public GrpcServer add(GrpcMethod method) {
        methods.put(method.getPath(), method);
        return this;
    }

    /// The largest request message accepted, compressed or not.
    ///
    /// @param bytes the limit; 4 MB by default
    /// @return this
    public GrpcServer setMaxMessageSize(int bytes) {
        this.maxMessage = bytes;
        return this;
    }

    /// @param path `/package.Service/Method`
    /// @return whether this server has the method
    public boolean has(String path) {
        return methods.containsKey(path);
    }

    /// Whether a content type is one this server answers.
    ///
    /// @param contentType the request's content type, may be null
    /// @return true for `application/grpc` and its variants
    public static boolean isGrpc(String contentType) {
        if (contentType == null || !contentType.regionMatches(true, 0, GRPC, 0, GRPC.length())) {
            return false;
        }
        // application/grpc, application/grpc+proto or application/grpc;params; not
        // application/grpc-web, which is a different framing.
        if (contentType.length() == GRPC.length()) {
            return true;
        }
        char next = contentType.charAt(GRPC.length());
        return next == '+' || next == ';';
    }

    private static boolean isWeb(String contentType) {
        return contentType != null
                && contentType.regionMatches(true, 0, GRPC_WEB, 0, GRPC_WEB.length());
    }

    // ------------------------------------------------------------ gRPC-Web, HTTP/1.1

    /// Answers gRPC-Web requests arriving as ordinary HTTP requests; anything
    /// else is left to the next handler.
    @Override
    public HttpServer.Response handle(final HttpServer.Request request) throws Exception {
        final String type = request.getHeader("content-type");
        if (!isWeb(type)) {
            return null;
        }
        if (!"POST".equals(request.getMethod())) {
            return HttpServer.Response.text(405, "gRPC-Web requires POST");
        }
        final Map<String, String> headers = headerMap(request.getHeaders());
        final byte[] body = request.getBodyBytes();
        final String target = request.getTarget();
        return HttpServer.Response.stream(200, GRPC_WEB_PROTO, new HttpServer.BodyWriter() {
            @Override
            public void writeTo(OutputStream output) throws IOException {
                serve(new BufferedWebTransport(body, output), target, headers);
            }
        });
    }

    private static Map<String, String> headerMap(Map raw) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw != null) {
            for (Object o : raw.entrySet()) {
                Map.Entry e = (Map.Entry) o;
                Object k = e.getKey();
                Object v = e.getValue();
                if (k != null && v != null) {
                    out.put(String.valueOf(k), v instanceof List
                            ? join((List) v) : String.valueOf(v));
                }
            }
        }
        return out;
    }

    private static String join(List values) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                b.append(',');
            }
            b.append(values.get(i));
        }
        return b.toString();
    }

    /// gRPC-Web over a buffered HTTP/1.1 request: the whole request body is
    /// known up front, and the response status and type are already decided by
    /// the time the body is written, so headers travel in the trailer frame.
    private static final class BufferedWebTransport implements GrpcServerTransport {
        private byte[] body;
        private final OutputStream out;

        BufferedWebTransport(byte[] body, OutputStream out) {
            this.body = body == null ? new byte[0] : body;
            this.out = out;
        }

        @Override
        public byte[] read() {
            byte[] b = body;
            body = null;
            return b;
        }

        @Override
        public void sendHeaders(String contentType, List<String> lines) {
            // Already sent by the HTTP layer as 200 with the gRPC-Web type.
        }

        @Override
        public void send(byte[] data) throws IOException {
            out.write(data);
            out.flush();
        }

        @Override
        public void finish(List<String> trailers) throws IOException {
            out.flush();
        }

        @Override
        public void trailersOnly(String contentType, List<String> lines) throws IOException {
            out.write(webTrailerFrame(lines));
            out.flush();
        }

        @Override
        public boolean isCancelled() {
            return false;
        }
    }

    static byte[] webTrailerFrame(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String line : lines) {
            int colon = line.indexOf(':');
            b.append(line, 0, colon).append(':').append(line.substring(colon + 1).trim()).append("\r\n");
        }
        byte[] text = GrpcMetadata.utf8(b.toString());
        byte[] frame = new byte[GrpcFrames.PREFIX_LENGTH + text.length];
        frame[0] = (byte) 0x80;
        GrpcFrames.writeLength(frame, 1, text.length);
        System.arraycopy(text, 0, frame, GrpcFrames.PREFIX_LENGTH, text.length);
        return frame;
    }

    // ------------------------------------------------------------ one call

    /// Serves one call over a transport. Never throws: every outcome becomes a
    /// gRPC status, and a transport that fails ends the call silently.
    ///
    /// @param transport the HTTP side
    /// @param target the request target, `/package.Service/Method`
    /// @param headers the request headers, lower-case names
    public void serve(GrpcServerTransport transport, String target, Map<String, String> headers) {
        String type = headers.get("content-type");
        boolean web = isWeb(type);
        String responseType = web ? GRPC_WEB_PROTO : GRPC;
        String path = target;
        int q = path.indexOf('?');
        if (q >= 0) {
            path = path.substring(0, q);
        }
        try {
            if (web && type.regionMatches(true, 0, "application/grpc-web-text", 0, 25)) {
                refuse(transport, responseType, GrpcStatus.UNIMPLEMENTED,
                        "application/grpc-web-text is not supported", null);
                return;
            }
            GrpcMethod method = methods.get(path);
            if (method == null) {
                refuse(transport, responseType, GrpcStatus.UNIMPLEMENTED,
                        "unknown method " + path, null);
                return;
            }
            String encoding = headers.get("grpc-encoding");
            boolean gzip = false;
            if (encoding != null && !"identity".equalsIgnoreCase(encoding)) {
                if (!"gzip".equalsIgnoreCase(encoding)) {
                    refuse(transport, responseType, GrpcStatus.UNIMPLEMENTED,
                            "unsupported grpc-encoding " + encoding, "grpc-accept-encoding: gzip");
                    return;
                }
                gzip = true;
            }
            long timeout = GrpcMetadata.parseTimeoutNanos(headers.get("grpc-timeout"));
            // nanoTime has an arbitrary origin, so "no deadline" is its own flag, and a
            // saturated timeout must not wrap the sum into the past.
            boolean hasDeadline = timeout >= 0;
            long now = System.nanoTime();
            long deadline = !hasDeadline ? 0 : timeout > Long.MAX_VALUE - Math.max(0, now)
                    ? Long.MAX_VALUE : now + timeout;
            Map<String, String> metadata = new LinkedHashMap<String, String>();
            for (Map.Entry<String, String> e : headers.entrySet()) {
                String name = e.getKey();
                if (!name.startsWith(":") && !name.startsWith("grpc-") && !"te".equals(name)
                        && !"content-type".equals(name) && !"content-length".equals(name)) {
                    metadata.put(name, e.getValue());
                }
            }
            GrpcContext context = new GrpcContext(path, metadata, hasDeadline, deadline, transport);
            new Call(this, method, transport, context, responseType, web, gzip).run();
        } catch (IOException gone) {
            // The client went away; there is nobody to tell.
        }
    }

    private static void refuse(GrpcServerTransport t, String type, int status, String message,
            String extra) throws IOException {
        List<String> lines = new ArrayList<String>();
        lines.add("grpc-status: " + status);
        lines.add("grpc-message: " + GrpcMetadata.encodeMessage(message));
        if (extra != null) {
            lines.add(extra);
        }
        t.trailersOnly(type, lines);
    }

    static byte[] encode(ProtoCodec codec, Object value) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            codec.write(new ProtoWriter(bytes), value);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new GrpcException(GrpcStatus.INTERNAL, "could not encode a message", e);
        }
    }

    static Object decode(ProtoCodec codec, byte[] message) {
        try {
            return codec.read(new ProtoReader(message));
        } catch (IOException e) {
            throw new GrpcException(GrpcStatus.INTERNAL, "could not parse a request message", e);
        } catch (RuntimeException e) {
            throw new GrpcException(GrpcStatus.INTERNAL, "could not parse a request message", e);
        }
    }

    /// The state of one call: reading requests, sending responses, ending once.
    private static final class Call implements Iterator, StreamObserver {
        private final GrpcMethod method;
        private final GrpcServerTransport transport;
        private final GrpcContext context;
        private final String responseType;
        private final boolean web;
        private final GrpcFrames.Decoder decoder;
        private final List<byte[]> queued = new ArrayList<byte[]>();
        private boolean inputEnded;
        private Object peeked;
        private boolean headersSent;
        private boolean finished;

        Call(GrpcServer server, GrpcMethod method, GrpcServerTransport transport,
                GrpcContext context, String responseType, boolean web, boolean gzip) {
            this.method = method;
            this.transport = transport;
            this.context = context;
            this.responseType = responseType;
            this.web = web;
            this.decoder = new GrpcFrames.Decoder(server.maxMessage, gzip);
        }

        void run() throws IOException {
            try {
                checkDeadline();
                switch (method.kind) {
                    case GrpcMethod.UNARY: {
                        Object request = single();
                        Object response = ((GrpcMethod.Unary) method.invoker).call(request, context);
                        checkDeadline();
                        if (response == null) {
                            throw new GrpcException(GrpcStatus.INTERNAL, "the handler returned null");
                        }
                        onNext(response);
                        break;
                    }
                    case GrpcMethod.SERVER_STREAMING:
                        ((GrpcMethod.ServerStreaming) method.invoker).call(single(), this, context);
                        break;
                    case GrpcMethod.CLIENT_STREAMING: {
                        Object response = ((GrpcMethod.ClientStreaming) method.invoker).call(this, context);
                        checkDeadline();
                        if (response == null) {
                            throw new GrpcException(GrpcStatus.INTERNAL, "the handler returned null");
                        }
                        onNext(response);
                        break;
                    }
                    default:
                        ((GrpcMethod.BidiStreaming) method.invoker).call(this, this, context);
                        break;
                }
                if (!finished) {
                    checkDeadline();
                    end(GrpcStatus.OK, null);
                }
            } catch (GrpcException e) {
                end(e.getStatus(), e.getMessage());
            } catch (TransportFailed e) {
                throw e.cause;
            } catch (StackOverflowError e) {
                // A runaway handler, not a broken VM: the call fails, the server goes on.
                LOG.error("gRPC method {} failed", method.path, e);
                end(GrpcStatus.UNKNOWN, null);
            } catch (VirtualMachineError e) {
                throw e;
            } catch (Throwable e) { //NOPMD AvoidCatchingThrowable - every handler failure must become a status
                LOG.error("gRPC method {} failed", method.path, e);
                end(GrpcStatus.UNKNOWN, null);
            }
        }

        private void checkDeadline() {
            if (context.isDeadlineExceeded()) {
                throw new GrpcException(GrpcStatus.DEADLINE_EXCEEDED, "deadline exceeded");
            }
        }

        private Object single() {
            if (!hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL, "the call carried no request message");
            }
            Object request = next();
            if (hasNext()) {
                throw new GrpcException(GrpcStatus.INTERNAL,
                        "a unary call carried more than one request message");
            }
            return request;
        }

        // ---- Iterator over request messages

        @Override
        public boolean hasNext() {
            if (peeked == null) {
                peeked = fetch();
            }
            return peeked != END;
        }

        @Override
        public Object next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            Object m = peeked;
            peeked = null;
            return m;
        }

        @Override
        public void remove() {
            throw new UnsupportedOperationException();
        }

        private Object fetch() {
            while (queued.isEmpty()) {
                if (inputEnded) {
                    return END;
                }
                byte[] bytes;
                try {
                    bytes = transport.read();
                } catch (IOException e) {
                    throw new TransportFailed(e);
                }
                if (bytes == null) {
                    inputEnded = true;
                    if (!decoder.isIdle()) {
                        throw new GrpcException(GrpcStatus.INTERNAL, "the request ended inside a message");
                    }
                } else {
                    queued.addAll(decoder.feed(bytes, 0, bytes.length));
                }
            }
            return decode(method.requestCodec, queued.remove(0));
        }

        // ---- StreamObserver over responses

        @Override
        public void onNext(Object value) {
            if (finished) {
                throw new IllegalStateException("the call already ended");
            }
            if (transport.isCancelled()) {
                throw new GrpcException(GrpcStatus.CANCELLED, "the client cancelled the call");
            }
            checkDeadline();
            byte[] frame = GrpcFrames.frame(encode(method.responseCodec, value));
            try {
                if (!headersSent) {
                    headersSent = true;
                    List<String> lines = new ArrayList<String>(context.responseHeaders);
                    lines.add("grpc-accept-encoding: gzip");
                    transport.sendHeaders(responseType, lines);
                }
                transport.send(frame);
            } catch (IOException e) {
                throw new TransportFailed(e);
            }
        }

        @Override
        public void onError(Throwable error) {
            if (error instanceof GrpcException) {
                GrpcException g = (GrpcException) error;
                endQuietly(g.getStatus(), g.getMessage());
            } else {
                LOG.error("gRPC method {} failed", method.path, error);
                endQuietly(GrpcStatus.UNKNOWN, null);
            }
        }

        @Override
        public void onCompleted() {
            endQuietly(GrpcStatus.OK, null);
        }

        private void endQuietly(int status, String message) {
            try {
                end(status, message);
            } catch (IOException e) {
                throw new TransportFailed(e);
            }
        }

        private void end(int status, String message) throws IOException {
            if (finished) {
                return;
            }
            finished = true;
            List<String> trailers = new ArrayList<String>();
            trailers.add("grpc-status: " + status);
            if (message != null && message.length() > 0) {
                trailers.add("grpc-message: " + GrpcMetadata.encodeMessage(message));
            }
            trailers.addAll(context.responseTrailers);
            if (!headersSent) {
                List<String> lines = new ArrayList<String>(context.responseHeaders);
                lines.addAll(trailers);
                transport.trailersOnly(responseType, lines);
            } else if (web) {
                transport.send(webTrailerFrame(trailers));
                transport.finish(null);
            } else {
                transport.finish(trailers);
            }
        }
    }

    /// A transport failure carried out of the iterator and the observer, whose
    /// signatures cannot throw IOException; unwrapped in [Call#run].
    private static final class TransportFailed extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final IOException cause;

        TransportFailed(IOException cause) {
            super(cause);
            this.cause = cause;
        }
    }
}
