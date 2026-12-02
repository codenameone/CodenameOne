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
package com.codename1.backend.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/// Makes a class a bean that serves a gRPC service. Each method carrying the
/// shared `@Rpc` annotation is one RPC of the service, and its signature decides
/// the shape:
///
/// ```java
/// @GrpcService("shop.Inventory")
/// public class Inventory {
///     @Rpc("Get") Stock get(Item item) { ... }                                   // unary
///     @Rpc("Watch") void watch(Item item, StreamObserver<Stock> out) { ... }     // server streaming
///     @Rpc("Load") Summary load(Iterator<Stock> in) { ... }                      // client streaming
///     @Rpc("Sync") void sync(Iterator<Stock> in, StreamObserver<Stock> out) { ... } // bidi
/// }
/// ```
///
/// Request and response types are `@ProtoMessage` classes. Any shape may take a
/// `GrpcContext` as its last parameter, for metadata, the deadline and trailers.
/// A thrown `GrpcException` ends the call with its status; any other exception
/// ends it with `UNKNOWN`. The build generates the dispatch code; nothing is
/// looked up by name at run time. The service answers native gRPC on HTTP/2 and
/// gRPC-Web on HTTP/1.1, on the server's own port.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE)
public @interface GrpcService {
    /// The fully qualified service name from the `.proto` file, `package.Service`.
    ///
    /// @return the service name
    String value();
}
