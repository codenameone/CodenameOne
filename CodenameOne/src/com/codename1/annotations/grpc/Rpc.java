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

/// Binds a method to a gRPC RPC: a [GrpcClient] interface method in an
/// application or a backend, or a method of a backend `@GrpcService`. The
/// `value` is the gRPC method name (e.g. `SayHello`) and is combined
/// with the interface-level [GrpcClient#value()] to form
/// `/<service>/<method>`. The optional [#service()] overrides the
/// interface-level service path for a single method (useful when an
/// interface aggregates calls into multiple services).
///
/// Applications call unary RPCs only (gRPC-Web carries no client
/// streaming). A backend supports all four shapes; it infers the shape
/// from the method signature.
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
@com.codename1.impl.SharedWithBackend
public @interface Rpc {
    /// The gRPC method name as declared in the `.proto` `rpc` line,
    /// e.g. `SayHello`. Joined to the service path via `/`.
    String value();

    /// Optional override of the interface-level service path. Empty
    /// string means inherit from [GrpcClient#value()].
    String service() default "";
}
