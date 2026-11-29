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
package com.codename1.backend.security;

import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;

/// Answers with a status and a body in the shape of Spring Boot's default error body:
/// `new HttpStatusEntryPoint(401)` for an API whose clients know how to
/// authenticate without being told.
///
/// The body is `{"timestamp":..,"status":401,"error":"Unauthorized","path":"/x"}`,
/// the shape of Boot's `/error` responses. This differs from Spring on purpose:
/// Spring's entry point only sets the status, so Boot sends no body. An empty
/// body broke clients that read the error body -- a
/// Codename One client's `RequestBuilder` reports an error code while reading
/// it, so with `Content-Length: 0` no error callback ever saw the 401
/// (issue 6353).
public final class HttpStatusEntryPoint implements AuthenticationEntryPoint {
    private final int status;

    public HttpStatusEntryPoint(int status) {
        if (status < 400 || status > 599) {
            throw new IllegalArgumentException("An entry point answers with an error status");
        }
        this.status = status;
    }

    @Override
    public HttpServer.Response commence(HttpServer.Request request,
                                        AuthenticationException authException) {
        return HttpServer.Response.json(status, errorBody(status, SecurityExchange.path(request),
                System.currentTimeMillis()));
    }

    /// Boot's `DefaultErrorAttributes` shape, with its timestamp format
    /// (`2026-01-31T09:05:07.123+00:00`, always UTC here).
    static String errorBody(int status, String path, long now) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<String, Object>();
        body.put("timestamp", timestamp(now));
        body.put("status", Integer.valueOf(status));
        body.put("error", HttpServer.reasonPhrase(status));
        body.put("path", path == null ? "" : path);
        return Json.write(body);
    }

    static String timestamp(long millis) {
        long days = Math.floorDiv(millis, 86400000L);
        long ms = Math.floorMod(millis, 86400000L);
        // Days since 1970-01-01 to a civil date (H. Hinnant's algorithm), as
        // java.time is not part of every runtime the backend is built for.
        long z = days + 719468;
        long era = (z >= 0 ? z : z - 146096) / 146097;
        long doe = z - era * 146097;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long day = doy - (153 * mp + 2) / 5 + 1;
        long month = mp < 10 ? mp + 3 : mp - 9;
        long year = yoe + era * 400 + (month <= 2 ? 1 : 0);
        StringBuilder sb = new StringBuilder(29);
        pad(sb, year, 4).append('-');
        pad(sb, month, 2).append('-');
        pad(sb, day, 2).append('T');
        pad(sb, ms / 3600000L, 2).append(':');
        pad(sb, ms / 60000L % 60, 2).append(':');
        pad(sb, ms / 1000L % 60, 2).append('.');
        pad(sb, ms % 1000L, 3).append("+00:00");
        return sb.toString();
    }

    private static StringBuilder pad(StringBuilder sb, long value, int width) {
        String digits = Long.toString(value);
        for (int i = digits.length(); i < width; i++) {
            sb.append('0');
        }
        return sb.append(digits);
    }
}
