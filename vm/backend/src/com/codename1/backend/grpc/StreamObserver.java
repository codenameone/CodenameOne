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

/// Receives the messages of a stream: the responses a streaming handler sends,
/// or the responses a client reads from a streaming call.
///
/// A handler calls [#onNext] once per message and ends the call with exactly one
/// of [#onCompleted] or [#onError]. Returning from a server streaming handler
/// without either completes the call with `OK`.
///
/// @param <T> the message type
public interface StreamObserver<T> {
    /// Sends (or receives) one message.
    ///
    /// @param value the message
    void onNext(T value);

    /// Ends the stream with an error. A [GrpcException] carries its status;
    /// anything else ends the call with `UNKNOWN`.
    ///
    /// @param error the failure
    void onError(Throwable error);

    /// Ends the stream with `OK`.
    void onCompleted();
}
