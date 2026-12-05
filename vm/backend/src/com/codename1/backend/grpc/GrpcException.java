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

/// A failed gRPC call: a status code other than [GrpcStatus#OK] and the
/// message that goes with it.
///
/// A server handler throws it to end a call with that status; the client throws
/// it when a call ends with one. Any other exception a handler throws is
/// reported to the caller as [GrpcStatus#UNKNOWN] with no message, so that an
/// internal error text never leaks to a peer by accident.
public class GrpcException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final int status;

    /// @param status a gRPC status code, see [GrpcStatus]
    /// @param message the human-readable status message, may be null
    public GrpcException(int status, String message) {
        super(message);
        this.status = status;
    }

    /// @param status a gRPC status code, see [GrpcStatus]
    /// @param message the human-readable status message, may be null
    /// @param cause the underlying failure
    public GrpcException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /// @return the gRPC status code
    public int getStatus() {
        return status;
    }

    @Override
    public String toString() {
        String m = getMessage();
        return "GrpcException: " + GrpcStatus.name(status) + (m == null ? "" : ": " + m);
    }
}
