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

import java.io.IOException;
import java.util.List;

/// The HTTP side of one gRPC call on the server, implemented by the HTTP
/// server for an HTTP/2 stream and by [GrpcServer] for gRPC-Web over HTTP/1.1.
///
/// Header lines are `name: value` strings.
public interface GrpcServerTransport {
    /// The next request bytes, blocking until some arrive.
    ///
    /// @return the bytes, or null once the client ended its side
    /// @throws IOException when the stream was reset or the connection failed
    byte[] read() throws IOException;

    /// Sends the response headers: status 200 and this content type.
    ///
    /// @param contentType the response content type
    /// @param lines further headers
    /// @throws IOException when the stream is gone
    void sendHeaders(String contentType, List<String> lines) throws IOException;

    /// Sends response bytes, after [#sendHeaders].
    ///
    /// @param data the bytes
    /// @throws IOException when the stream is gone
    void send(byte[] data) throws IOException;

    /// Ends the response with these trailers, after [#sendHeaders]; null ends
    /// it with no trailers.
    ///
    /// @param trailers the trailer lines, or null
    /// @throws IOException when the stream is gone
    void finish(List<String> trailers) throws IOException;

    /// Answers with headers only, ending the stream: a gRPC "trailers-only"
    /// response, used when the call fails before any message was sent.
    ///
    /// @param contentType the response content type
    /// @param lines the headers, the status among them
    /// @throws IOException when the stream is gone
    void trailersOnly(String contentType, List<String> lines) throws IOException;

    /// @return whether the client cancelled or the stream was reset
    boolean isCancelled();
}
