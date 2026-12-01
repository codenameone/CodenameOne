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

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.codename1.backend.Json;
import java.util.Map;
import org.junit.jupiter.api.Test;

/// Issue 6353: the entry point answers with Spring Boot's default error body.
class HttpStatusEntryPointTest {
    @Test
    void bodyHasBootsShape() throws Exception {
        Map<String, Object> body = Json.parseObject(
                HttpStatusEntryPoint.errorBody(401, "/api/me", 0L));
        assertEquals("1970-01-01T00:00:00.000+00:00", body.get("timestamp"));
        assertEquals(401, ((Number) body.get("status")).intValue());
        assertEquals("Unauthorized", body.get("error"));
        assertEquals("/api/me", body.get("path"));
        assertEquals(4, body.size());
    }

    @Test
    void timestampsAreUtcIso() {
        assertEquals("2026-11-29T13:05:07.042+00:00",
                HttpStatusEntryPoint.timestamp(1795957507042L));
        assertEquals("2000-02-29T23:59:59.999+00:00",
                HttpStatusEntryPoint.timestamp(951868799999L));
    }
}
