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
package com.codename1.annotations.grpc;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Marks an interface as a gRPC client that the build-time annotation
/// processor wires up to a generated implementation: gRPC-Web in an
/// application, native gRPC over HTTP/2 in a backend. Each
/// abstract method must carry an [Rpc] annotation naming the gRPC
/// method, and at most one non-callback parameter -- the request
/// message, a `@ProtoMessage`-annotated POJO. In an application the
/// final parameter is an `OnComplete<Response<ResponseMessage>>`
/// callback; in a backend methods are blocking and may stream (see the
/// backend's `com.codename1.backend.grpc` package).
///
/// The fully qualified service path defaults to
/// `<value()>/<methodName>` -- for example
/// `helloworld.Greeter/SayHello`. Override per-method via
/// [Rpc#service()] when the service path needs to differ from the
/// interface-level default.
///
/// The processor emits a `<SimpleName>Impl` class in generated-sources
/// and registers it with the runtime's client registry
/// (`com.codename1.io.grpc.GrpcClients` in an application) so the
/// interface's `static T of(String baseUrl)` factory can return an
/// instance without the project source referencing the impl directly.
/// Mirrors `com.codename1.annotations.rest.RestClient`.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
@com.codename1.impl.SharedWithBackend
public @interface GrpcClient {
    /// Fully qualified gRPC service path (without leading slash), e.g.
    /// `helloworld.Greeter`. Combined with each method's [Rpc#value()]
    /// to form the request URI segment `/<service>/<method>` appended
    /// to the `baseUrl`. Empty string means each method must specify
    /// the full service path via [Rpc#service()].
    String value() default "";
}
