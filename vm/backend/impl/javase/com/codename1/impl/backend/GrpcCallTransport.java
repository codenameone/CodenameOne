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
package com.codename1.impl.backend;

import com.codename1.backend.h2.H2Connection;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/// The HTTP/2 exchange under one outbound gRPC call, spoken here in pure Java
/// over a connection of its own: cleartext HTTP/2 with prior knowledge for
/// `http://`, TLS with ALPN `h2` for `https://`. The JDK's HTTP client drops
/// trailers, which is where gRPC puts its status, so it cannot be used.
///
/// Single threaded: the caller's own thread reads the socket whenever it waits
/// for the peer, for headers, data or flow-control credit.
///
/// Internal; `GrpcChannel` is the API.
public final class GrpcCallTransport {
    private final Socket socket;
    private boolean hasDeadline;
    private long deadlineNanos;
    private final InputStream in;
    private final OutputStream out;
    private final H2Connection h2 = new H2Connection(false);
    private final byte[] buffer = new byte[16384];
    private final int id;

    private GrpcCallTransport(Socket socket, List<String> headers) throws IOException {
        this.socket = socket;
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
        int opened = h2.open(headers, false);
        if (opened < 0) {
            throw new IOException("could not open an HTTP/2 stream");
        }
        this.id = opened;
        flush();
    }

    /// Starts the call: connects and sends the request headers.
    ///
    /// @param url the full URL, `http://` (cleartext HTTP/2) or `https://`
    /// @param headers "name: value" request headers
    /// @param connectTimeoutMillis the connect timeout, 0 for none
    /// @param deadlineMillis the call's deadline from now, negative for none; a read
    ///        that would wait past it fails instead of blocking
    /// @return the call
    /// @throws IOException when the connection fails
    public static GrpcCallTransport open(String url, List<String> headers, int connectTimeoutMillis,
            long deadlineMillis) throws IOException {
        URI uri = URI.create(url);
        boolean tls = "https".equalsIgnoreCase(uri.getScheme());
        if (!tls && !"http".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("a gRPC target is http:// or https://, not " + url);
        }
        String host = uri.getHost();
        int port = uri.getPort() > 0 ? uri.getPort() : tls ? 443 : 80;
        Socket socket = new Socket(); //NOPMD CloseResource - kept open as this transport's connection, closed by close() or below on failure
        boolean ok = false;
        try {
            socket.connect(new InetSocketAddress(host, port), Math.max(0, connectTimeoutMillis));
            socket.setTcpNoDelay(true);
            if (tls) {
                Socket wrapped = ((SSLSocketFactory) SSLSocketFactory.getDefault()) //NOPMD CloseResource - replaces the plain socket as the connection
                        .createSocket(socket, host, port, true);
                if (!(wrapped instanceof SSLSocket)) {
                    wrapped.close();
                    throw new IOException("the JDK's TLS socket factory made no SSLSocket");
                }
                SSLSocket ssl = (SSLSocket) wrapped; //NOPMD CloseResource - the same connection under its TLS type
                SSLParameters params = ssl.getSSLParameters();
                params.setApplicationProtocols(new String[] {"h2"});
                params.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(params);
                ssl.startHandshake();
                if (!"h2".equals(ssl.getApplicationProtocol())) {
                    throw new IOException(host + ":" + port + " did not agree to HTTP/2");
                }
                socket = ssl;
            }
            String path = uri.getRawPath() == null || uri.getRawPath().length() == 0
                    ? "/" : uri.getRawPath();
            List<String> all = new ArrayList<String>();
            all.add(":method");
            all.add("POST");
            all.add(":scheme");
            all.add(tls ? "https" : "http");
            all.add(":path");
            all.add(path);
            all.add(":authority");
            all.add(uri.getPort() > 0 ? host + ":" + port : host);
            for (String line : headers) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    all.add(asciiLower(line.substring(0, colon).trim()));
                    all.add(line.substring(colon + 1).trim());
                }
            }
            GrpcCallTransport call = new GrpcCallTransport(socket, all);
            if (deadlineMillis >= 0) {
                call.hasDeadline = true;
                call.deadlineNanos = System.nanoTime() + deadlineMillis * 1000000L;
            }
            ok = true;
            return call;
        } finally {
            if (!ok) {
                socket.close();
            }
        }
    }

    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    private void flush() throws IOException {
        byte[] bytes = h2.drain();
        if (bytes.length > 0) {
            out.write(bytes);
            out.flush();
        }
    }

    private void pump() throws IOException {
        flush();
        if (h2.isDead()) {
            throw new IOException("HTTP/2 connection failed: " + h2.getDeathReason());
        }
        if (hasDeadline) {
            // Rounded up, so the timeout never fires before the deadline has passed.
            long remaining = (deadlineNanos - System.nanoTime() + 999999L) / 1000000L;
            if (remaining <= 0) {
                throw new java.net.SocketTimeoutException("gRPC deadline exceeded");
            }
            socket.setSoTimeout((int) Math.min(Integer.MAX_VALUE, remaining));
        }
        int n = in.read(buffer, 0, buffer.length);
        if (n < 0) {
            throw new IOException("HTTP/2 connection closed");
        }
        if (!h2.receive(buffer, 0, n)) {
            flush();
            throw new IOException("HTTP/2 connection failed: " + h2.getDeathReason());
        }
        flush();
    }

    private H2Connection.Stream live() throws IOException {
        H2Connection.Stream s = h2.stream(id);
        if (s == null) {
            throw new IOException("the HTTP/2 stream is gone");
        }
        return s;
    }

    /// Sends request bytes, waiting for flow-control credit.
    ///
    /// @param data the bytes
    /// @throws IOException when the call failed
    public void write(byte[] data) throws IOException {
        h2.sendData(id, data, 0, data.length, false);
        flush();
        for (;;) {
            int pending = h2.pending(id);
            if (pending < 0) {
                throw new IOException("the gRPC stream was reset");
            }
            if (pending == 0) {
                return;
            }
            pump();
        }
    }

    /// Ends the request side.
    ///
    /// @throws IOException when the call failed
    public void endRequest() throws IOException {
        H2Connection.Stream s = live();
        if (!s.localEnded) {
            h2.sendData(id, new byte[0], 0, 0, true);
            flush();
        }
    }

    /// Waits for the response headers, without ending the request.
    ///
    /// @return the HTTP status
    /// @throws IOException when the call failed
    public int status() throws IOException {
        String s = H2Connection.value(awaitHeaders(), ":status");
        try {
            return s == null ? -1 : Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private List<String> awaitHeaders() throws IOException {
        for (;;) {
            H2Connection.Stream s = live();
            if (s.headers != null) {
                return s.headers;
            }
            if (s.reset) {
                throw new IOException("the gRPC stream was reset, HTTP/2 error " + s.resetCode);
            }
            pump();
        }
    }

    /// @return the response headers, lower-case names to their first value
    /// @throws IOException when the call failed
    public Map<String, String> headers() throws IOException {
        return map(awaitHeaders());
    }

    /// The next response bytes, blocking.
    ///
    /// @return the bytes, or null at the end of the response
    /// @throws IOException when the call failed
    public byte[] read() throws IOException {
        awaitHeaders();
        for (;;) {
            byte[] data = h2.takeData(id);
            if (data != null && data.length > 0) {
                flush();
                return data;
            }
            H2Connection.Stream s = live();
            if (s.reset) {
                throw new IOException("the gRPC stream was reset, HTTP/2 error " + s.resetCode);
            }
            if (s.remoteEnded) {
                return null;
            }
            pump();
        }
    }

    /// @return the trailers, once [#read] answered null
    /// @throws IOException when the call failed
    public Map<String, String> trailers() throws IOException {
        H2Connection.Stream s = live();
        if (s.trailers != null) {
            return map(s.trailers);
        }
        // A trailers-only response carries its status in the headers block.
        return s.headers == null ? new LinkedHashMap<String, String>() : map(s.headers);
    }

    /// Ends the call, cancelling it when it has not finished.
    public void close() {
        try {
            H2Connection.Stream s = h2.stream(id);
            if (s != null && !s.isClosed()) {
                h2.reset(id);
            }
            h2.shutdown();
            flush();
        } catch (IOException ignored) {
            // Closing anyway.
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Nothing more to do.
            }
        }
    }

    private static Map<String, String> map(List<String> alt) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (int i = 0; i + 1 < alt.size(); i += 2) {
            if (!out.containsKey(alt.get(i))) {
                out.put(alt.get(i), alt.get(i + 1));
            }
        }
        return out;
    }
}
