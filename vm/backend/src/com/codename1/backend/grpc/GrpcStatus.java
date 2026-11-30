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

/// The gRPC status codes, as they travel in the `grpc-status` trailer.
///
/// The numbers are the wire values from the gRPC specification and never change;
/// the names are the ones every gRPC implementation prints, so a log line here
/// reads the same as one from the peer.
public final class GrpcStatus {
    /// Not an error: the call completed.
    public static final int OK = 0;
    /// The call was cancelled, usually by the caller.
    public static final int CANCELLED = 1;
    /// An error that fits no other code.
    public static final int UNKNOWN = 2;
    /// The caller sent an argument that is invalid whatever the server's state.
    public static final int INVALID_ARGUMENT = 3;
    /// The deadline passed before the call completed.
    public static final int DEADLINE_EXCEEDED = 4;
    /// The requested entity does not exist.
    public static final int NOT_FOUND = 5;
    /// The entity the caller tried to create already exists.
    public static final int ALREADY_EXISTS = 6;
    /// The caller is not allowed to do this.
    public static final int PERMISSION_DENIED = 7;
    /// A resource, such as a quota or a message size limit, ran out.
    public static final int RESOURCE_EXHAUSTED = 8;
    /// The system is not in the state the call requires.
    public static final int FAILED_PRECONDITION = 9;
    /// The call was aborted, typically by a concurrency conflict.
    public static final int ABORTED = 10;
    /// A value was outside the valid range.
    public static final int OUT_OF_RANGE = 11;
    /// The method is not implemented by this server.
    public static final int UNIMPLEMENTED = 12;
    /// An invariant the server relies on was broken.
    public static final int INTERNAL = 13;
    /// The service is currently unavailable; a retry may succeed.
    public static final int UNAVAILABLE = 14;
    /// Data was lost or corrupted.
    public static final int DATA_LOSS = 15;
    /// The caller has no valid credentials.
    public static final int UNAUTHENTICATED = 16;

    private static final String[] NAMES = {
        "OK", "CANCELLED", "UNKNOWN", "INVALID_ARGUMENT", "DEADLINE_EXCEEDED",
        "NOT_FOUND", "ALREADY_EXISTS", "PERMISSION_DENIED", "RESOURCE_EXHAUSTED",
        "FAILED_PRECONDITION", "ABORTED", "OUT_OF_RANGE", "UNIMPLEMENTED",
        "INTERNAL", "UNAVAILABLE", "DATA_LOSS", "UNAUTHENTICATED"
    };

    private GrpcStatus() {
    }

    /// The conventional name of a code, or `CODE_<n>` for one outside the table.
    ///
    /// @param code a gRPC status code
    /// @return its name
    public static String name(int code) {
        if (code >= 0 && code < NAMES.length) {
            return NAMES[code];
        }
        return "CODE_" + code;
    }

    /// The status a gRPC client must report for an HTTP response that carried no
    /// `grpc-status` at all, per the gRPC "HTTP to gRPC status code mapping".
    ///
    /// @param httpStatus the HTTP status of the response
    /// @return the gRPC code to report
    public static int fromHttpStatus(int httpStatus) {
        switch (httpStatus) {
            case 400:
                return INTERNAL;
            case 401:
                return UNAUTHENTICATED;
            case 403:
                return PERMISSION_DENIED;
            case 404:
                return UNIMPLEMENTED;
            case 429:
            case 502:
            case 503:
            case 504:
                return UNAVAILABLE;
            default:
                return UNKNOWN;
        }
    }

    /// Parses a `grpc-status` value. Anything that is not a plain decimal number
    /// is a peer speaking something other than gRPC, reported as `UNKNOWN`.
    ///
    /// @param value the trailer value, possibly null
    /// @return the code, or `UNKNOWN` when the value is missing or malformed
    public static int parse(String value) {
        if (value == null || value.length() == 0 || value.length() > 9) {
            return UNKNOWN;
        }
        int n = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return UNKNOWN;
            }
            n = n * 10 + (c - '0');
        }
        return n;
    }
}
