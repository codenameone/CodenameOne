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

import java.io.ByteArrayOutputStream;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;

/// The real backend, forked on a free port with its own SQLite file (or the database
/// `OFFICE_E2E_DATABASE_URL` names) and blob directory, for the end-to-end tests.
final class ForkedBackend {
    /// The password every account these tests register has.
    static final String PASSWORD = "a-long-password";
    private static final String REDIRECT = "http://127.0.0.1/callback";

    /// `http://127.0.0.1:<port>`.
    final String base;
    /// Where its database, blobs and signing key live.
    final File dir;
    /// The server process.
    final Process process;

    private ForkedBackend(String base, File dir, Process process) {
        this.base = base;
        this.dir = dir;
        this.process = process;
    }

    /// The server's log.
    File log() {
        return new File(dir.getParentFile(), dir.getName() + ".log");
    }

    /// Forks the server and waits until it answers discovery.
    static ForkedBackend start() throws Exception {
        File dir = Files.createTempDirectory("office-e2e").toFile();
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        String base = "http://127.0.0.1:" + port;
        // The settings, as name and value. The JVM server takes them as -D options; the
        // native binary (-Doffice.backend.native=<path>, which is how the server ships)
        // takes the same names as environment variables, upper-cased with dots as
        // underscores, which is how a deployment sets them.
        List<String[]> settings = new ArrayList<String[]>();
        settings.add(new String[]{"cn1.server.port", String.valueOf(port)});
        settings.add(new String[]{"cn1.server.address", "127.0.0.1"});
        // a fresh database: let the ORM create the schema rather than refuse it
        settings.add(new String[]{"cn1.orm.createTables", "true"});
        settings.add(new String[]{"office.registration", "open"});
        // OFFICE_E2E_DATABASE_URL points the server at an empty PostgreSQL or MySQL
        // database instead (apps/office/scripts/test-on-database.sh sets it).
        String database = System.getenv("OFFICE_E2E_DATABASE_URL");
        settings.add(new String[]{"cn1.datasource.url", database != null && database.length() > 0 ? database
                : "jdbc:sqlite:" + new File(dir, "office.db").getAbsolutePath()});
        settings.add(new String[]{"office.storage.dir", new File(dir, "blobs").getAbsolutePath()});
        settings.add(new String[]{"cn1.security.authorizationserver.issuer", base});
        // the token signing key, made here the way `openssl genpkey` would (PKCS#8 PEM)
        java.security.KeyPairGenerator gen = java.security.KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        File pem = new File(dir.getParentFile(), dir.getName() + "-signing.pem");
        Files.write(pem.toPath(), ("-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(gen.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n").getBytes(StandardCharsets.UTF_8));
        settings.add(new String[]{"cn1.security.authorizationserver.jwk.keys", pem.getAbsolutePath()});
        return fork(base, dir, settings, null);
    }

    /// Forks the server as a deployment starts it with no configuration at all: an
    /// empty working directory, no properties file, nothing set but the port and
    /// address and `settings`, and `CN1_PROFILE` set to `profile` (or unset when it is
    /// null). `OFFICE_DEMO_ACCOUNTS` is unset too, so only `settings` can turn it on.
    static ForkedBackend bare(String profile, String[]... settings) throws Exception {
        File dir = Files.createTempDirectory("office-bare").toFile();
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        String base = "http://127.0.0.1:" + port;
        List<String[]> all = new ArrayList<String[]>();
        all.add(new String[]{"cn1.server.port", String.valueOf(port)});
        all.add(new String[]{"cn1.server.address", "127.0.0.1"});
        for (String[] setting : settings) {
            all.add(setting);
        }
        return fork(base, dir, all, profile);
    }

    private static ForkedBackend fork(String base, File dir, List<String[]> settings, String profile)
            throws Exception {
        List<String> cmd = new ArrayList<String>();
        String nativeServer = System.getProperty("office.backend.native");
        ProcessBuilder builder;
        if (nativeServer != null && nativeServer.length() > 0) {
            cmd.add(new File(nativeServer).getAbsolutePath());
            builder = new ProcessBuilder(cmd);
            // the inherited flag is cleared first: a setting below may set it again
            builder.environment().remove("OFFICE_DEMO_ACCOUNTS");
            for (String[] setting : settings) {
                builder.environment().put(environmentName(setting[0]), setting[1]);
            }
        } else {
            String cp = System.getProperty("office.backend.classes") + File.pathSeparator
                    + new String(Files.readAllBytes(new File(System.getProperty("office.backend.classpath")).toPath()),
                    StandardCharsets.UTF_8).trim();
            cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
            cmd.add("-cp");
            cmd.add(cp);
            for (String[] setting : settings) {
                cmd.add("-D" + setting[0] + "=" + setting[1]);
            }
            cmd.add("com.codenameone.office.api.BackendApplication");
            builder = new ProcessBuilder(cmd);
            builder.environment().remove("OFFICE_DEMO_ACCOUNTS");
        }
        if (profile == null) {
            builder.environment().remove("CN1_PROFILE");
        } else {
            builder.environment().put("CN1_PROFILE", profile);
        }
        ForkedBackend b = new ForkedBackend(base, dir, builder.directory(dir)
                .redirectErrorStream(true).redirectOutput(new File(dir.getParentFile(), dir.getName() + ".log")).start());
        long until = System.currentTimeMillis() + 60000;
        while (true) {
            try {
                if (http(base, "GET", "/.well-known/cn1-office", null, null, null).code == 200) {
                    return b;
                }
            } catch (IOException notYet) {
                // not listening yet
            }
            if (!b.process.isAlive() || System.currentTimeMillis() > until) {
                b.stop();
                throw new IllegalStateException("the backend did not start; see " + b.log());
            }
            Thread.sleep(250);
        }
    }

    /// The environment variable the server reads for a setting: upper case, dots and dashes
    /// as underscores, so cn1.server.port is CN1_SERVER_PORT.
    static String environmentName(String key) {
        StringBuilder out = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c >= 'a' && c <= 'z') {
                out.append((char) (c - ('a' - 'A')));
            } else if (c == '.' || c == '-') {
                out.append('_');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    /// Stops the server.
    void stop() throws InterruptedException {
        process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
    }

    /// One HTTP answer.
    static final class Answer {
        int code;
        String body;
        String location;
        String cookie;
    }

    /// A request to `base + path`, following no redirect.
    static Answer http(String base, String method, String path, String type, String body, String cookie)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookie != null) {
            c.setRequestProperty("Cookie", "CN1SESSION=" + cookie);
        }
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", type);
            try (OutputStream o = c.getOutputStream()) {
                o.write(body.getBytes(StandardCharsets.UTF_8));
            }
        }
        Answer a = new Answer();
        a.code = c.getResponseCode();
        a.location = c.getHeaderField("Location");
        List<String> cookies = c.getHeaderFields().get("Set-Cookie");
        if (cookies != null) {
            for (String sc : cookies) {
                if (sc.startsWith("CN1SESSION=")) {
                    int end = sc.indexOf(';');
                    a.cookie = sc.substring(11, end < 0 ? sc.length() : end);
                }
            }
        }
        InputStream in = a.code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            try (InputStream i = in) {
                i.transferTo(out);
            }
        }
        a.body = new String(out.toByteArray(), StandardCharsets.UTF_8);
        return a;
    }

    static String enc(String s) throws IOException {
        return URLEncoder.encode(s, "UTF-8");
    }

    /// The string value of `name` in a flat JSON object, or null.
    static String field(String json, String name) {
        int at = json.indexOf("\"" + name + "\"");
        if (at < 0) {
            return null;
        }
        int start = json.indexOf('"', json.indexOf(':', at) + 1) + 1;
        return json.substring(start, json.indexOf('"', start));
    }

    /// Registers `<name>@office.test` through the real API.
    ///
    /// #### Returns
    ///
    /// the account's user name
    String register(String name) throws IOException {
        Answer reg = http(base, "POST", "/api/account/register", "application/json",
                "{\"email\":\"" + name + "@office.test\",\"password\":\"" + PASSWORD + "\"}", null);
        if (reg.code != 200) {
            throw new IOException("registering " + name + ": " + reg.code + " " + reg.body);
        }
        return field(reg.body, "username");
    }

    /// Registers an account and signs it in the way the app does (login, authorize with
    /// PKCE, token).
    ///
    /// #### Returns
    ///
    /// `{user name, access token}`
    String[] account(String name) throws Exception {
        String user = register(name);
        Answer login = http(base, "POST", "/login", "application/x-www-form-urlencoded",
                "username=" + enc(user) + "&password=" + enc(PASSWORD), null);
        if (login.cookie == null) {
            throw new IOException("no session for " + user + ": " + login.code);
        }
        String verifier = "e2e-verifier-" + name + "-0123456789abcdefghijklmnopqrstuvwxyz";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        Answer auth = http(base, "GET", "/oauth2/authorize?response_type=code&client_id=" + OfficeServer.CLIENT_ID
                + "&redirect_uri=" + enc(REDIRECT) + "&scope=openid%20profile&state=s&nonce=n&code_challenge="
                + challenge + "&code_challenge_method=S256", null, null, login.cookie);
        String loc = auth.location;
        if (loc == null || loc.indexOf("code=") < 0) {
            throw new IOException("no code: " + auth.code + " " + loc);
        }
        int at = loc.indexOf("code=") + 5;
        int end = loc.indexOf('&', at);
        String code = loc.substring(at, end < 0 ? loc.length() : end);
        Answer tok = http(base, "POST", "/oauth2/token", "application/x-www-form-urlencoded",
                "grant_type=authorization_code&code=" + code + "&redirect_uri=" + enc(REDIRECT)
                        + "&code_verifier=" + verifier + "&client_id=" + OfficeServer.CLIENT_ID, null);
        String token = field(tok.body, "access_token");
        if (token == null) {
            throw new IOException("no token: " + tok.body);
        }
        return new String[]{user, token};
    }
}
