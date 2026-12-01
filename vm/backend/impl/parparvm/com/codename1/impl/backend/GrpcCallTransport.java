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

import com.codename1.backend.Web;
import com.codename1.backend.WebClient;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// The HTTP/2 exchange under one outbound gRPC call: libcurl through a
/// full-duplex `Web.Exchange`. The JavaSE twin speaks HTTP/2 itself.
///
/// Internal; `GrpcChannel` is the API.
public final class GrpcCallTransport {
    private final WebClient client;
    private final Web.Exchange exchange;
    private boolean hasDeadline;
    private long deadlineNanos;
    private OutputStream body;
    private InputStream in;
    private final byte[] buffer = new byte[16384];
    private boolean requestEnded;

    private GrpcCallTransport(WebClient client, Web.Exchange exchange) {
        this.client = client;
        this.exchange = exchange;
    }

    /// Starts the call: sends the request headers.
    ///
    /// @param url the full URL, `http://` (cleartext HTTP/2) or `https://`
    /// @param headers "name: value" request headers
    /// @param connectTimeoutMillis the connect timeout, 0 for the default
    /// @param deadlineMillis the call's deadline from now, negative for none; a read
    ///        that would wait past it fails instead of blocking
    /// @return the call
    /// @throws IOException when the connection fails
    public static GrpcCallTransport open(String url, List<String> headers, int connectTimeoutMillis,
            long deadlineMillis) throws IOException {
        WebClient client = new WebClient().setRequireHttp2(true);
        if (connectTimeoutMillis > 0) {
            client.setConnectTimeoutMillis(connectTimeoutMillis);
        }
        // A stream ignores the request timeout. With a deadline, the read timeout
        // bounds a peer that stalls past it, and read() checks the deadline itself
        // so one that trickles bytes is stopped too. Without one, a quiet stream
        // (a watch, a subscription) may wait as long as it likes, as gRPC allows.
        client.setReadTimeoutMillis(deadlineMillis >= 0
                ? (int) Math.max(1, Math.min(Integer.MAX_VALUE, deadlineMillis)) : 0);
        boolean ok = false;
        try {
            Web.Exchange exchange = client.open("POST", url, headers, -1);
            ok = true;
            GrpcCallTransport call = new GrpcCallTransport(client, exchange);
            if (deadlineMillis >= 0) {
                call.hasDeadline = true;
                call.deadlineNanos = System.nanoTime() + deadlineMillis * 1000000L;
            }
            return call;
        } finally {
            if (!ok) {
                client.close();
            }
        }
    }

    /// Sends request bytes.
    ///
    /// @param data the bytes
    /// @throws IOException when the call failed
    public void write(byte[] data) throws IOException {
        if (body == null) {
            body = exchange.getRequestBody();
        }
        body.write(data, 0, data.length);
    }

    /// Ends the request side.
    ///
    /// @throws IOException when the call failed
    public void endRequest() throws IOException {
        if (requestEnded) {
            return;
        }
        requestEnded = true;
        if (body == null) {
            body = exchange.getRequestBody();
        }
        body.close();
    }

    /// Waits for the response headers, without ending the request.
    ///
    /// @return the HTTP status
    /// @throws IOException when the call failed
    public int status() throws IOException {
        return exchange.getStatusWhileSending();
    }

    /// @return the response headers, lower-case names to their first value
    /// @throws IOException when the call failed
    public Map<String, String> headers() throws IOException {
        exchange.getStatusWhileSending();
        return first(exchange.getHeaderValueMap());
    }

    /// The next response bytes, blocking.
    ///
    /// @return the bytes, or null at the end of the response
    /// @throws IOException when the call failed
    public byte[] read() throws IOException {
        exchange.getStatusWhileSending();
        if (in == null) {
            in = exchange.getResponseBody();
        }
        checkDeadline();
        int n = in.read(buffer, 0, buffer.length);
        checkDeadline();
        if (n < 0) {
            return null;
        }
        byte[] out = new byte[n];
        System.arraycopy(buffer, 0, out, 0, n);
        return out;
    }

    /// @return the trailers, once [#read] answered null
    /// @throws IOException when the call failed
    public Map<String, String> trailers() throws IOException {
        return first(exchange.getTrailers());
    }

    private void checkDeadline() throws IOException {
        if (hasDeadline && System.nanoTime() - deadlineNanos >= 0) {
            close();
            throw new IOException("gRPC deadline exceeded");
        }
    }

    /// Ends the call, cancelling it when it has not finished.
    public void close() {
        exchange.close();
        client.close();
    }

    private static Map<String, String> first(Map all) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Object k : all.keySet()) {
            Object v = all.get(k);
            if (v instanceof List && !((List) v).isEmpty()) {
                out.put(String.valueOf(k), String.valueOf(((List) v).get(0)));
            }
        }
        return out;
    }
}
