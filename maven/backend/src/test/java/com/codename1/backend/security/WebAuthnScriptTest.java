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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Spring Security's `/login/webauthn.js`, as served: a page written against
/// Spring's `setupLogin` and `setupRegistration` works unchanged.
class WebAuthnScriptTest {
    @TempDir
    File dir;

    @Test
    @DisplayName("GET /login/webauthn.js is served to anybody, as JavaScript")
    void served() throws Exception {
        HttpServer.Response r = WebAuthnScript.response();
        assertEquals(200, r.getStatus());
        assertTrue(r.getContentType().startsWith("text/javascript"), r.getContentType());
        String body = new String(r.getBody(), "UTF-8");
        assertTrue(body.contains("window.setupLogin = function (headers, contextPath, signinButton)"));
        assertTrue(body.contains("window.setupRegistration = function (headers, contextPath, ui)"));
    }

    /// The script run in node against stubbed `fetch` and `navigator`; what it
    /// sent and where it went.
    private Map<String, Object> run(String mode) throws Exception {
        Process probe;
        try {
            probe = new ProcessBuilder("node", "--version").redirectErrorStream(true).start();
        } catch (java.io.IOException none) {
            probe = null;
        }
        Assumptions.assumeTrue(probe != null && probe.waitFor() == 0, "node is not installed");
        File script = new File(dir, "webauthn.js");
        Files.write(script.toPath(), WebAuthnScript.response().getBody());
        File harness = new File(dir, "harness.js");
        try (InputStream in = getClass().getResourceAsStream("webauthn-script-harness.js")) {
            Files.copy(in, harness.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        Process p = new ProcessBuilder("node", harness.getPath(), script.getPath(), mode)
                .redirectErrorStream(true).start();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        try (InputStream in = p.getInputStream()) {
            for (int n; (n = in.read(chunk)) > 0; ) {
                bytes.write(chunk, 0, n);
            }
        }
        String out = new String(bytes.toByteArray(), "UTF-8").trim();
        assertEquals(0, p.waitFor(), out);
        return Json.parseObject(out);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> call(Map<String, Object> run, int i) {
        return (Map<String, Object>) ((List<Object>) run.get("calls")).get(i);
    }

    @Test
    @DisplayName("setupLogin: options, a signature over the decoded challenge, the answer posted, the redirect followed")
    @SuppressWarnings("unchecked")
    void signIn() throws Exception {
        Map<String, Object> run = run("login");
        assertEquals("/ctx/webauthn/authenticate/options", call(run, 0).get("url"));
        assertEquals("POST", call(run, 0).get("method"));
        assertEquals("tok", ((Map<String, Object>) call(run, 0).get("headers")).get("X-CSRF-TOKEN"));
        Map<String, Object> get = (Map<String, Object>) run.get("get");
        assertEquals("[0, 1, 2]", String.valueOf(get.get("challenge")));
        assertEquals("[[1, 2]]", String.valueOf(get.get("ids")));
        Map<String, Object> answer = call(run, 1);
        assertEquals("/ctx/login/webauthn", answer.get("url"));
        assertEquals("tok", ((Map<String, Object>) answer.get("headers")).get("X-CSRF-TOKEN"));
        Map<String, Object> body = (Map<String, Object>) answer.get("body");
        assertEquals("AQI", body.get("id"));
        assertEquals("AQI", body.get("rawId"));
        assertEquals("public-key", body.get("credType"));
        Map<String, Object> response = (Map<String, Object>) body.get("response");
        assertEquals("CQ", response.get("authenticatorData"));
        assertEquals("e30", response.get("clientDataJSON"));
        assertEquals("Bwc", response.get("signature"));
        assertEquals("BQY", response.get("userHandle"));
        assertEquals("/next", run.get("href"));
    }

    @Test
    @DisplayName("setupLogin: a refused sign-in goes to /login?error, as Spring's does")
    void refused() throws Exception {
        assertEquals("/ctx/login?error", run("refused").get("href"));
    }

    @Test
    @DisplayName("setupRegistration: Spring's envelope with the label, then ?success")
    @SuppressWarnings("unchecked")
    void register() throws Exception {
        Map<String, Object> run = run("register");
        assertEquals("/ctx/webauthn/register/options", call(run, 0).get("url"));
        Map<String, Object> create = (Map<String, Object>) run.get("create");
        assertEquals("[0, 1, 2]", String.valueOf(create.get("challenge")));
        assertEquals("[5, 6]", String.valueOf(create.get("user")));
        assertEquals("[[1, 2]]", String.valueOf(create.get("ids")));
        Map<String, Object> sent = (Map<String, Object>) call(run, 1).get("body");
        Map<String, Object> envelope = (Map<String, Object>) sent.get("publicKey");
        assertEquals("Work laptop", envelope.get("label"));
        Map<String, Object> credential = (Map<String, Object>) envelope.get("credential");
        assertEquals("AQI", credential.get("rawId"));
        Map<String, Object> response = (Map<String, Object>) credential.get("response");
        assertEquals("oQ", response.get("attestationObject"));
        assertEquals("[internal]", String.valueOf(response.get("transports")));
        assertEquals("/ctx/webauthn/register?success", run.get("href"));
    }

    @Test
    @DisplayName("setupRegistration: a delete form sends DELETE with the headers; ?success shows the notice")
    @SuppressWarnings("unchecked")
    void deleteAndNotice() throws Exception {
        Map<String, Object> run = run("delete");
        assertEquals("DELETE", call(run, 0).get("method"));
        assertEquals("/ctx/webauthn/register/AQI", call(run, 0).get("url"));
        assertEquals("tok", ((Map<String, Object>) call(run, 0).get("headers")).get("X-CSRF-TOKEN"));
        assertEquals("/ctx/webauthn/register?success", run.get("href"));
        assertEquals(Boolean.FALSE, run.get("successShown"));
        assertEquals(Boolean.TRUE, run("registered").get("successShown"));
    }
}
