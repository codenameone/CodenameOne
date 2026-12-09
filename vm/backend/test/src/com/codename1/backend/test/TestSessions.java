/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

import com.codename1.backend.Backend;
import com.codename1.backend.HttpServer;
import com.codename1.impl.backend.BackendAccess;

/// Sessions for a request a test builds itself and hands straight to a bean --
/// what Spring's `MockHttpServletRequest` gave with its own session. A request
/// the server never received has no session store, so `getSession` refuses;
/// [#attach] gives it the running backend's, and [#finish] stores the session
/// as the server would when it answers, returning the cookie the next request
/// presents to find it again:
///
/// ```java
/// HttpServer.Request first = TestSessions.attach(HttpServer.Request.of("GET", "/", null, null));
/// service.remember(first);
/// String cookie = TestSessions.finish(first);
/// HttpServer.Request second = TestSessions.attach(HttpServer.Request.of("GET", "/",
///         java.util.Collections.singletonMap("Cookie", cookie), null));
/// ```
public final class TestSessions {
    private TestSessions() {
    }

    /// `request`, now able to find and create sessions in the running backend.
    public static HttpServer.Request attach(HttpServer.Request request) {
        BackendAccess.get().attachSessions(running(), request);
        return request;
    }

    /// Stores the session `request` used and returns the `name=value` cookie
    /// naming it; null when the request created no session and rotated none.
    public static String finish(HttpServer.Request request) {
        return BackendAccess.get().finishSessions(running(), request);
    }

    private static Backend running() {
        Backend b = Backend.running();
        if (b == null) {
            throw new IllegalStateException("TestSessions needs a running backend: "
                    + "use it from a @BackendTest");
        }
        return b;
    }
}
