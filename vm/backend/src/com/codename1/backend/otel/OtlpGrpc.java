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
package com.codename1.backend.otel;

import com.codename1.backend.grpc.GrpcChannel;
import com.codename1.backend.grpc.GrpcException;
import com.codename1.backend.grpc.GrpcStatus;

import java.util.List;

/// OTLP over gRPC (`cn1.otel.protocol=grpc`): the same protobuf export
/// requests the HTTP exporters build, sent as unary calls to the collector's
/// `TraceService/Export` and `MetricsService/Export`, by default on port 4317.
///
/// The outcome is reported as the HTTP status the exporters already act on,
/// so retries follow one rule: `UNAVAILABLE`, `RESOURCE_EXHAUSTED` and
/// `DEADLINE_EXCEEDED` are retried, as the OTLP specification lists them;
/// anything else drops the batch.
final class OtlpGrpc {
    static final String TRACES = "/opentelemetry.proto.collector.trace.v1.TraceService/Export";
    static final String METRICS = "/opentelemetry.proto.collector.metrics.v1.MetricsService/Export";
    private static final long DEADLINE_MILLIS = 10000;

    private OtlpGrpc() {
    }

    /// The gRPC target of an endpoint setting: scheme, host and port, with any
    /// path dropped, since a gRPC method names its own.
    static String target(String endpoint) {
        String e = endpoint.trim();
        int scheme = e.indexOf("://");
        int slash = scheme < 0 ? -1 : e.indexOf('/', scheme + 3);
        return slash < 0 ? e : e.substring(0, slash);
    }

    /// Sends one export request.
    ///
    /// @param target `http://host:port` or `https://host:port`
    /// @param method [#TRACES] or [#METRICS]
    /// @param headers "Name: value" lines from the headers setting
    /// @param body the protobuf export request
    /// @return {Integer status, byte[] response or null, String error or null}
    static Object[] export(String target, String method, List headers, byte[] body) {
        GrpcChannel channel = GrpcChannel.forTarget(target).withDeadlineMillis(DEADLINE_MILLIS);
        for (Object o : headers) {
            String line = String.valueOf(o);
            int colon = line.indexOf(':');
            if (colon > 0) {
                channel = channel.withMetadata(asciiLower(line.substring(0, colon).trim()),
                        line.substring(colon + 1).trim());
            }
        }
        try {
            byte[] response = channel.unary(method, body);
            return new Object[] {Integer.valueOf(200), response, null};
        } catch (GrpcException e) {
            int status;
            switch (e.getStatus()) {
                // The statuses the OTLP/gRPC specification calls retryable.
                case GrpcStatus.UNAVAILABLE:
                case GrpcStatus.CANCELLED:
                case GrpcStatus.ABORTED:
                case GrpcStatus.OUT_OF_RANGE:
                case GrpcStatus.DATA_LOSS:
                    status = 503;
                    break;
                case GrpcStatus.RESOURCE_EXHAUSTED:
                    status = 429;
                    break;
                case GrpcStatus.DEADLINE_EXCEEDED:
                    status = 504;
                    break;
                default:
                    status = 400;
                    break;
            }
            return new Object[] {Integer.valueOf(status), null,
                    "gRPC " + GrpcStatus.name(e.getStatus()) + ": " + e.getMessage()};
        } catch (RuntimeException e) {
            // A bad target or a malformed reply must not unwind the exporter thread;
            // report it as a failed attempt like any unreachable collector.
            return new Object[] {Integer.valueOf(-1), null, "gRPC export failed: " + e};
        }
    }

    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }
}
