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

import com.codename1.io.grpc.ProtoCodec;

import java.util.Iterator;

/// One method a [GrpcServer] serves: its path, its shape, the codecs of its
/// messages and the code that runs it.
///
/// The build generates these from `@GrpcService` beans, so nothing is looked up
/// by name at run time. They can also be built by hand with the factories.
public final class GrpcMethod {
    /// One request, one response.
    public static final int UNARY = 0;
    /// One request, a stream of responses.
    public static final int SERVER_STREAMING = 1;
    /// A stream of requests, one response.
    public static final int CLIENT_STREAMING = 2;
    /// Streams both ways.
    public static final int BIDI_STREAMING = 3;

    /// Runs a unary method.
    public interface Unary {
        /// @param request the request message
        /// @param context the call
        /// @return the response message
        /// @throws Exception ends the call with a status
        Object call(Object request, GrpcContext context) throws Exception;
    }

    /// Runs a server streaming method.
    public interface ServerStreaming {
        /// @param request the request message
        /// @param responses where the responses go
        /// @param context the call
        /// @throws Exception ends the call with a status
        void call(Object request, StreamObserver responses, GrpcContext context) throws Exception;
    }

    /// Runs a client streaming method.
    public interface ClientStreaming {
        /// @param requests the request messages, read as they arrive
        /// @param context the call
        /// @return the response message
        /// @throws Exception ends the call with a status
        Object call(Iterator requests, GrpcContext context) throws Exception;
    }

    /// Runs a bidirectional streaming method.
    public interface BidiStreaming {
        /// @param requests the request messages, read as they arrive
        /// @param responses where the responses go
        /// @param context the call
        /// @throws Exception ends the call with a status
        void call(Iterator requests, StreamObserver responses, GrpcContext context) throws Exception;
    }

    final String path;
    final int kind;
    final ProtoCodec requestCodec;
    final ProtoCodec responseCodec;
    final Object invoker;

    private GrpcMethod(String service, String method, int kind, ProtoCodec requestCodec,
            ProtoCodec responseCodec, Object invoker) {
        this.path = "/" + service + "/" + method;
        this.kind = kind;
        this.requestCodec = requestCodec;
        this.responseCodec = responseCodec;
        this.invoker = invoker;
    }

    /// @param service the fully qualified service, `package.Service`
    /// @param method the method name
    /// @param req the request codec
    /// @param resp the response codec
    /// @param invoker the code
    /// @return the method
    public static GrpcMethod unary(String service, String method, ProtoCodec req,
            ProtoCodec resp, Unary invoker) {
        return new GrpcMethod(service, method, UNARY, req, resp, invoker);
    }

    /// @param service the fully qualified service, `package.Service`
    /// @param method the method name
    /// @param req the request codec
    /// @param resp the response codec
    /// @param invoker the code
    /// @return the method
    public static GrpcMethod serverStreaming(String service, String method, ProtoCodec req,
            ProtoCodec resp, ServerStreaming invoker) {
        return new GrpcMethod(service, method, SERVER_STREAMING, req, resp, invoker);
    }

    /// @param service the fully qualified service, `package.Service`
    /// @param method the method name
    /// @param req the request codec
    /// @param resp the response codec
    /// @param invoker the code
    /// @return the method
    public static GrpcMethod clientStreaming(String service, String method, ProtoCodec req,
            ProtoCodec resp, ClientStreaming invoker) {
        return new GrpcMethod(service, method, CLIENT_STREAMING, req, resp, invoker);
    }

    /// @param service the fully qualified service, `package.Service`
    /// @param method the method name
    /// @param req the request codec
    /// @param resp the response codec
    /// @param invoker the code
    /// @return the method
    public static GrpcMethod bidiStreaming(String service, String method, ProtoCodec req,
            ProtoCodec resp, BidiStreaming invoker) {
        return new GrpcMethod(service, method, BIDI_STREAMING, req, resp, invoker);
    }

    /// @return `/package.Service/Method`
    public String getPath() {
        return path;
    }

    /// @return one of [#UNARY], [#SERVER_STREAMING], [#CLIENT_STREAMING], [#BIDI_STREAMING]
    public int getKind() {
        return kind;
    }
}
