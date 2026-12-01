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
package com.codename1.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// Issue 6353: Spring Boot's session keys are read when the cn1.session.* key
/// is unset.
class SessionsSpringKeysTest {
    private static Config config(String... pairs) {
        Properties p = new Properties();
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return Config.of(p, "test");
    }

    @Test
    void durationsReadAsBootReadsThem() {
        assertEquals(1800, Sessions.durationSeconds("1800"));
        assertEquals(30, Sessions.durationSeconds("30s"));
        assertEquals(1800, Sessions.durationSeconds("30m"));
        assertEquals(43200, Sessions.durationSeconds("12h"));
        assertEquals(7 * 86400, Sessions.durationSeconds("7d"));
        assertEquals(1, Sessions.durationSeconds("500ms"));
        assertEquals(1800, Sessions.durationSeconds("PT30M"));
        assertEquals(86400 + 3600 + 1, Sessions.durationSeconds("P1DT1H0.5S"));
        assertEquals(-1, Sessions.durationSeconds("thirty"));
        assertEquals(-1, Sessions.durationSeconds("30w"));
        assertEquals(-1, Sessions.durationSeconds("P1DT"));
        assertEquals(86400, Sessions.durationSeconds("P1D"));
        // Would wrap a long in seconds.
        assertEquals(-1, Sessions.durationSeconds("999999999999999d"));
        assertEquals(-1, Sessions.durationSeconds("PT"));
    }

    @Test
    void springKeysApplyAndOwnKeysWin() throws IOException {
        Sessions s = Sessions.configure(config("server.servlet.session.timeout", "12h",
                "server.servlet.session.cookie.name", "SESSION",
                "spring.session.store-type", "none"), false, null, null);
        assertEquals(43200, Sessions.timeout(config("server.servlet.session.timeout", "12h")));
        assertEquals(60, Sessions.timeout(config("server.servlet.session.timeout", "12h",
                "cn1.session.timeout", "60")));
        assertEquals(1800, Sessions.timeout(config()));
        assertEquals("db", Sessions.store(config("spring.session.store-type", "jdbc")));
        assertEquals("kv", Sessions.store(config("spring.session.store-type", "redis")));
        assertEquals("memory", Sessions.store(config("spring.session.store-type", "jdbc",
                "cn1.session.store", "memory")));
        assertEquals("SESSION", Sessions.setting(config("server.servlet.session.cookie.name",
                "SESSION"), "cn1.session.cookie", "server.servlet.session.cookie.name", "X"));
        assertThrows(IOException.class, () -> Sessions.configure(
                config("server.servlet.session.timeout", "soon"), false, null, null));
        assertThrows(IOException.class, () -> Sessions.configure(
                config("server.servlet.session.timeout", "1h", "spring.session.store-type",
                        "jdbc"), false, null, null));
        s.close();
    }
}
