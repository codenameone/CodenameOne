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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/// What a gRPC handler can learn about its call and add to the answer: the
/// request metadata, the deadline, whether the client went away, and response
/// headers and trailers.
///
/// Declare it as the last parameter of a `@GrpcService` method to receive it.
public final class GrpcContext {
    private final String method;
    private final Map<String, String> metadata;
    private final boolean hasDeadline;
    private final long deadlineNanos;
    private final GrpcServerTransport transport;
    final List<String> responseHeaders = new ArrayList<String>();
    final List<String> responseTrailers = new ArrayList<String>();

    GrpcContext(String method, Map<String, String> metadata, boolean hasDeadline, long deadlineNanos,
            GrpcServerTransport transport) {
        this.method = method;
        this.metadata = metadata;
        this.hasDeadline = hasDeadline;
        this.deadlineNanos = deadlineNanos;
        this.transport = transport;
    }

    /// @return the full method name, `/package.Service/Method`
    public String getMethod() {
        return method;
    }

    /// A request metadata value. Names are lower case; a binary (`-bin`)
    /// value is returned as the base64 text it was sent as, see [#getBinary].
    ///
    /// @param name the header name
    /// @return the value or null
    public String get(String name) {
        return metadata.get(name);
    }

    /// A binary request metadata value, decoded.
    ///
    /// @param name a name ending in `-bin`
    /// @return the bytes, or null when absent or not base64
    public byte[] getBinary(String name) {
        String v = metadata.get(name);
        return v == null ? null : GrpcMetadata.decodeBinary(v);
    }

    /// @return every request metadata entry, read only
    public Map<String, String> getMetadata() {
        return Collections.unmodifiableMap(metadata);
    }

    /// @return milliseconds until the client's deadline, or -1 without one;
    ///         0 once it has passed
    public long getRemainingMillis() {
        if (!hasDeadline) {
            return -1;
        }
        long left = deadlineNanos - System.nanoTime();
        return left <= 0 ? 0 : left / 1000000L;
    }

    /// @return whether the deadline has passed
    public boolean isDeadlineExceeded() {
        return hasDeadline && System.nanoTime() - deadlineNanos >= 0;
    }

    /// @return whether the client cancelled or the stream was reset
    public boolean isCancelled() {
        return transport.isCancelled();
    }

    /// Adds a response header. Only effective before the first response
    /// message is sent.
    ///
    /// @param name lower-case name
    /// @param value the value
    public void addHeader(String name, String value) {
        responseHeaders.add(name + ": " + value);
    }

    /// Adds a response trailer, sent with the status.
    ///
    /// @param name lower-case name, not a `grpc-` reserved one
    /// @param value the value
    public void addTrailer(String name, String value) {
        responseTrailers.add(name + ": " + value);
    }

    /// Adds a binary response trailer.
    ///
    /// @param name a name ending in `-bin`
    /// @param value the bytes
    public void addBinaryTrailer(String name, byte[] value) {
        responseTrailers.add(name + ": " + GrpcMetadata.encodeBinary(value));
    }
}
