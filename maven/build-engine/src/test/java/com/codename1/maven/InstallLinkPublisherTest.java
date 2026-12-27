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
package com.codename1.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.build.SystemStreamLog;
import com.codename1.builders.BuildException;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstallLinkPublisherTest {
    @TempDir
    Path dir;
    private HttpServer server;
    private String base;
    private String request;
    private String sent;
    private int code = 200;
    private String answer = "{\"url\":\"https://cn1.co/orbit\",\"qrSvg\":\"<svg/>\",\"targets\":["
            + "{\"key\":\"play\",\"label\":\"Google Play\",\"url\":\"https://p\"}]}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            request = ex.getRequestMethod() + " " + ex.getRequestURI() + " "
                    + ex.getRequestHeaders().getFirst("Authorization");
            byte[] in = new byte[8192];
            int n = 0;
            try (InputStream is = ex.getRequestBody()) {
                for (int r = is.read(in); r > 0; r = is.read(in, n, in.length - n)) {
                    n += r;
                }
            }
            sent = new String(in, 0, n, StandardCharsets.UTF_8);
            byte[] out = answer.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(code, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static Properties settings(String... pairs) {
        Properties p = new Properties();
        p.setProperty("codename1.packageName", "com.example.orbit");
        for (int i = 0; i < pairs.length; i += 2) {
            p.setProperty(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private String publish(Properties p, File qr) throws BuildException {
        return new InstallLinkPublisher(new SystemStreamLog()).publish(base, "tok", p, qr);
    }

    @Test
    void sendsTheHintsAndSavesTheQrCode() throws Exception {
        File qr = dir.resolve("out/link.svg").toFile();
        assertEquals("https://cn1.co/orbit", publish(settings("codename1.displayName", "Orbit",
                "codename1.version", "1.2", "codename1.arg.install.slug", "orbit",
                "codename1.arg.install.play", " https://${var.host} ", "codename1.arg.var.host", "p", "codename1.arg.install.ios.beta", "https://b",
                "codename1.arg.install.mac", "", "codename1.arg.ios.buildType", "release"), qr));
        assertEquals("PUT /appsec/7.0/install-links/com.example.orbit Bearer tok", request);
        JSONObject body = new JSONObject(sent);
        assertEquals("Orbit", body.getString("name"));
        assertEquals("1.2", body.getString("version"));
        assertEquals("orbit", body.getString("slug"));
        assertEquals("https://p", body.getJSONObject("targets").getString("play"));
        assertEquals("https://b", body.getJSONObject("targets").getString("ios.beta"));
        assertEquals(2, body.getJSONObject("targets").length());
        assertEquals("<svg/>", new String(Files.readAllBytes(qr.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    void aSlugAloneLeavesTheAddressesOut() throws Exception {
        publish(settings("codename1.arg.install.slug", "orbit"), dir.resolve("link.svg").toFile());
        assertEquals("orbit", new JSONObject(sent).getString("slug"));
        assertFalse(new JSONObject(sent).has("targets"));
    }

    @Test
    void reportsWhatTheServerRefused() {
        code = 400;
        answer = "{\"message\":\"Google Play addresses are on play.google.com.\"}";
        File qr = dir.resolve("link.svg").toFile();
        BuildException e = assertThrows(BuildException.class, () -> publish(settings(), qr));
        assertTrue(e.getMessage().contains("play.google.com"), e.getMessage());
        assertFalse(qr.exists());
    }

    @Test
    void anotherServersAnswerIsNotASavedLink() {
        answer = "{}";
        assertThrows(BuildException.class, () -> publish(settings(), dir.resolve("link.svg").toFile()));
    }

    @Test
    void aProjectWithNoInstallHintIsNotConfigured() {
        assertFalse(InstallLinkPublisher.isConfigured(settings("codename1.arg.invite.slug", "orbit")));
        assertTrue(InstallLinkPublisher.isConfigured(settings("codename1.arg.install.play", "")));
    }
}
