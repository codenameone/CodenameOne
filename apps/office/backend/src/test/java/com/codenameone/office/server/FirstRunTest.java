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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ServerSocket;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// A private server exactly as a jar started with no configuration runs: the
/// backend is forked in an empty temporary working directory, so it finds no
/// properties file, no profile and no Office setting (only the port to listen
/// on is passed). It boots on its defaults, the first account registered
/// becomes the administrator although registration defaults to invite-only,
/// and the second is refused until invited.
class FirstRunTest {
    private static final String PASSWORD = "long-enough-pass";
    private static Process server;
    private static File dir;
    private static String base;

    @BeforeAll
    static void startServer() throws Exception {
        dir = Files.createTempDirectory("office-first-run").toFile();
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        base = "http://127.0.0.1:" + port;
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add("-Dcn1.server.port=" + port);
        cmd.add("-Dcn1.server.address=127.0.0.1");
        cmd.add("com.codenameone.office.api.BackendApplication");
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
                .redirectOutput(new File(dir, "server.log"));
        // no profile from the environment either
        pb.environment().remove("CN1_PROFILE");
        server = pb.start();
        long until = System.currentTimeMillis() + 60000;
        while (true) {
            try {
                if (http("GET", "/.well-known/cn1-office", null, null, null)[0].equals("200")) {
                    break;
                }
            } catch (IOException notYet) {
                // not listening yet
            }
            if (!server.isAlive() || System.currentTimeMillis() > until) {
                fail("the backend did not start; see " + new File(dir, "server.log").getAbsolutePath());
            }
            Thread.sleep(250);
        }
    }

    @AfterAll
    static void stopServer() throws Exception {
        if (server != null) {
            server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    /// Answers the status code, the body, the session cookie and the redirect.
    /// `cookie` is a session, or "Bearer " and an access token.
    private static String[] http(String method, String path, String type, String body, String cookie)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookie != null && cookie.startsWith("Bearer ")) {
            c.setRequestProperty("Authorization", cookie);
        } else if (cookie != null) {
            c.setRequestProperty("Cookie", "CN1SESSION=" + cookie);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", type);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        String session = null;
        List<String> cookies = c.getHeaderFields().get("Set-Cookie");
        if (cookies != null) {
            for (String sc : cookies) {
                if (sc.startsWith("CN1SESSION=")) {
                    int end = sc.indexOf(';');
                    session = sc.substring(11, end < 0 ? sc.length() : end);
                }
            }
        }
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String text = "";
        if (in != null) {
            try (InputStream i = in) {
                text = new String(i.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return new String[] {String.valueOf(code), text, session, c.getHeaderField("Location")};
    }

    private static String[] register(String email) throws IOException {
        return http("POST", "/api/account/register", "application/json",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}", null);
    }

    private static String field(String json, String name) {
        int at = json.indexOf("\"" + name + "\":\"");
        if (at < 0) {
            return null;
        }
        at += name.length() + 4;
        return json.substring(at, json.indexOf('"', at));
    }

    /// Signs in with the password and the authorization-code flow, the way the
    /// app does, and answers the bearer header for the access token.
    private static String bearer(String user) throws Exception {
        String[] login = http("POST", "/login", "application/x-www-form-urlencoded",
                "username=" + URLEncoder.encode(user, "UTF-8") + "&password=" + PASSWORD, null);
        assertTrue(login[2] != null, "no session for " + user + ": " + login[0]);
        String redirect = URLEncoder.encode("http://127.0.0.1/callback", "UTF-8");
        String verifier = "first-run-verifier-0123456789abcdefghijklmnopqrstuvwxyz";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        String[] auth = http("GET", "/oauth2/authorize?response_type=code&client_id=office-app"
                + "&redirect_uri=" + redirect + "&scope=openid%20profile&state=s&nonce=n&code_challenge="
                + challenge + "&code_challenge_method=S256", null, null, login[2]);
        String loc = auth[3];
        assertTrue(loc != null && loc.indexOf("code=") >= 0, "no code: " + auth[0] + " " + loc);
        int at = loc.indexOf("code=") + 5;
        int end = loc.indexOf('&', at);
        String code = loc.substring(at, end < 0 ? loc.length() : end);
        String[] tok = http("POST", "/oauth2/token", "application/x-www-form-urlencoded",
                "grant_type=authorization_code&code=" + code + "&redirect_uri=" + redirect
                        + "&code_verifier=" + verifier + "&client_id=office-app", null);
        String token = field(tok[1], "access_token");
        assertTrue(token != null, "no token: " + tok[1]);
        return "Bearer " + token;
    }

    @Test
    void firstAccountIsTheAdministratorAndTheSecondIsNot() throws Exception {
        assertFalse(new File(dir, "application.properties").exists());
        String[] first = register("owner@private.test");
        assertEquals("200", first[0], first[1]);
        assertEquals("200", http("GET", "/api/settings", null, null, bearer(field(first[1], "username")))[0],
                "the first account administers the server");
        String[] second = register("second@private.test");
        assertEquals("403", second[0], "invite-only after the first account: " + second[1]);
    }
}
