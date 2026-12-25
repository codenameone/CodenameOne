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
package com.codenameone.office.server;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The demonstration accounts, with their published password and alice an admin,
/// exist only when office.demo.accounts says so: a dev profile alone, as a server
/// left on `CN1_PROFILE=dev` at a public address, has none. With the flag the server
/// warns loudly in its log. Each case forks the server as a deployment starts it (the native binary under
/// -Doffice.backend.native).
class DemoAccountsFlagTest {
    // DemoAccounts.ALICE and DemoAccounts.PASSWORD: this module does not see the backend's classes
    private static final String ALICE = "alice@office.example";
    private static final String DEMO_PASSWORD = "office-demo";
    private static String base;

    private static int status(String method, String path, String form) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (form != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) {
                o.write(form.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        List<String> cookies = c.getHeaderFields().get("Set-Cookie");
        boolean session = false;
        if (cookies != null) {
            for (String sc : cookies) {
                session |= sc.startsWith("CN1SESSION=");
            }
        }
        // a sign-in answers with a session when it succeeded
        return form != null && session ? 1 : code;
    }

    private static boolean aliceSignsIn() throws IOException {
        return status("POST", "/login", "username=" + URLEncoder.encode(ALICE, "UTF-8")
                + "&password=" + DEMO_PASSWORD) == 1;
    }

    private static String run(boolean demo) throws Exception {
        ForkedBackend server = demo ? ForkedBackend.bare("dev", new String[]{"office.demo.accounts", "true"})
                : ForkedBackend.bare("dev");
        base = server.base;
        try {
            boolean signedIn = aliceSignsIn();
            server.stop();
            String log = new String(Files.readAllBytes(server.log().toPath()), StandardCharsets.UTF_8);
            return signedIn + "\n" + log;
        } finally {
            server.stop();
        }
    }

    @Test
    void aDevProfileAloneHasNoDemoAccounts() throws Exception {
        String r = run(false);
        assertTrue(r.startsWith("false"), "alice signed in on a plain dev profile");
        assertFalse(r.indexOf("office.demo.accounts is on") >= 0, "warned without the flag");
    }

    @Test
    void theFlagCreatesThemAndWarns() throws Exception {
        String r = run(true);
        assertTrue(r.startsWith("true"), "alice could not sign in with the flag on");
        assertTrue(r.indexOf("WARNING: office.demo.accounts is on") >= 0, "no warning in the log");
    }
}
