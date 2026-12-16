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
package com.codename1.backend.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.HttpSession;
import java.util.Collections;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class TestSessionsTest {

    private static final HttpServer.Handler NOTHING = new HttpServer.Handler() {
        @Override
        public HttpServer.Response handle(HttpServer.Request request) {
            return null;
        }
    };

    @Test
    void aSessionOfOneBuiltRequestIsFoundByTheNextThroughItsCookie() throws Exception {
        Backend backend = Backend.builder(Config.of(new Properties(), "dev")).quiet().port(0)
                .handler(NOTHING).start();
        try {
            HttpServer.Request first = TestSessions.attach(HttpServer.Request.of("GET", "/", null, null));
            first.getSession(true).setAttribute("touch", "hn");
            String cookie = TestSessions.finish(first);
            assertNotNull(cookie, "a created session is named by a cookie");

            HttpServer.Request second = TestSessions.attach(HttpServer.Request.of("GET", "/",
                    Collections.singletonMap("Cookie", cookie), null));
            HttpSession found = second.getSession(false);
            assertNotNull(found, "the cookie finds the stored session");
            assertEquals("hn", found.getAttribute("touch"));
            assertNull(TestSessions.finish(second), "reusing a session sends no new cookie");

            HttpServer.Request stranger = TestSessions.attach(HttpServer.Request.of("GET", "/", null, null));
            assertNull(stranger.getSession(false), "no cookie, no session");
        } finally {
            backend.stop();
        }
    }
}
