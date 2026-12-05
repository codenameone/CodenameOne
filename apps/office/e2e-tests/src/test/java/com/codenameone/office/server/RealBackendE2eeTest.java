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

import com.codename1.io.ConnectionRequest;
import com.codename1.io.NetworkManager;
import com.codename1.io.RequestAuthorizer;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.util.AsyncResource;
import com.codenameone.office.api.DocumentApiImpl;
import com.codenameone.office.api.KeyApiImpl;
import com.codenameone.office.e2ee.DeviceIdentity;
import com.codenameone.office.e2ee.E2eeClient;
import com.codenameone.office.e2ee.KeyPins;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// End-to-end encryption against the real backend over HTTP: a forked server with
/// its own database and blob directory, and two app clients driving it the way the
/// app does. Run with `-Doffice.e2e`; see this module's pom.
@CodenameOneTest
public class RealBackendE2eeTest {
    private static final String PASSWORD = "a-long-password";
    private static final String REDIRECT = "http://127.0.0.1/callback";
    /// The content of the end-to-end encrypted document; must never reach the server.
    private static final String MARKER = "E2EE-PLAINTEXT-MARKER-7f3a9c";
    /// An end-to-end document's title: the scan's "E2EE-PLAINTEXT" prefix covers it.
    private static final String TITLE = "E2EE-PLAINTEXT-TITLE-2d81";
    /// The content of a server-processed document; must be found, or the scan is blind.
    private static final String CONTROL = "SERVER-PROCESSED-CONTROL-2b8d1e";

    private static Process server;
    private static File dir;
    private static String base;
    /// The bearer token of whichever user the next request is made as. Calls are
    /// sequential (each waits for its answer), so one authorizer serves both users.
    private static String current;

    @BeforeAll
    public static void startServer() throws Exception {
        dir = Files.createTempDirectory("office-e2e").toFile();
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        base = "http://127.0.0.1:" + port;
        String cp = System.getProperty("office.backend.classes") + File.pathSeparator
                + new String(Files.readAllBytes(new File(System.getProperty("office.backend.classpath")).toPath()),
                StandardCharsets.UTF_8).trim();
        List<String> cmd = new ArrayList<String>();
        cmd.add(System.getProperty("java.home") + File.separator + "bin" + File.separator + "java");
        cmd.add("-cp");
        cmd.add(cp);
        cmd.add("-Dcn1.server.port=" + port);
        cmd.add("-Dcn1.server.address=127.0.0.1");
        // a fresh database: let the ORM create the schema rather than refuse it
        cmd.add("-Dcn1.orm.createTables=true");
        cmd.add("-Doffice.registration=open");
        // OFFICE_E2E_DATABASE_URL points the server at an empty PostgreSQL or MySQL
        // database instead (apps/office/scripts/test-on-database.sh sets it).
        String database = System.getenv("OFFICE_E2E_DATABASE_URL");
        cmd.add("-Dcn1.datasource.url=" + (database != null && database.length() > 0 ? database
                : "jdbc:sqlite:" + new File(dir, "office.db").getAbsolutePath()));
        cmd.add("-Doffice.storage.dir=" + new File(dir, "blobs").getAbsolutePath());
        cmd.add("-Dcn1.security.authorizationserver.issuer=" + base);
        // the token signing key, made here the way `openssl genpkey` would (PKCS#8 PEM)
        java.security.KeyPairGenerator gen = java.security.KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        File pem = new File(dir.getParentFile(), dir.getName() + "-signing.pem");
        Files.write(pem.toPath(), utf8("-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(gen.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n"));
        cmd.add("-Dcn1.security.authorizationserver.jwk.keys=" + pem.getAbsolutePath());
        cmd.add("com.codenameone.office.api.BackendApplication");
        server = new ProcessBuilder(cmd).directory(dir).redirectErrorStream(true)
                .redirectOutput(new File(dir.getParentFile(), dir.getName() + ".log")).start();
        long until = System.currentTimeMillis() + 60000;
        while (true) {
            try {
                if (http("GET", "/.well-known/cn1-office", null, null, null).code == 200) {
                    break;
                }
            } catch (IOException notYet) {
                // not listening yet
            }
            if (!server.isAlive() || System.currentTimeMillis() > until) {
                fail("the backend did not start; see " + dir.getAbsolutePath() + ".log");
            }
            Thread.sleep(250);
        }
        NetworkManager.getInstance().setAuthorizer(base + "/api", new RequestAuthorizer() {
            @Override
            public String getAuthorization(ConnectionRequest request) {
                return current == null ? null : "Bearer " + current;
            }

            @Override
            public AsyncResource<Boolean> refreshAuthorization(ConnectionRequest request, String rejected) {
                return null;
            }
        });
    }

    @AfterAll
    public static void stopServer() throws Exception {
        NetworkManager.getInstance().setAuthorizer(base + "/api", null);
        if (server != null) {
            server.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    static final class Answer {
        int code;
        String body;
        String location;
        String cookie;
    }

    static Answer http(String method, String path, String type, String body, String cookie) throws IOException {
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

    static String field(String json, String name) {
        int at = json.indexOf("\"" + name + "\"");
        if (at < 0) {
            return null;
        }
        int start = json.indexOf('"', json.indexOf(':', at) + 1) + 1;
        return json.substring(start, json.indexOf('"', start));
    }

    /// Registers `name` and signs in with the password and the authorization-code
    /// flow, the way the app does; answers the username and the access token.
    static String[] account(String name) throws Exception {
        Answer reg = http("POST", "/api/account/register", "application/json",
                "{\"email\":\"" + name + "@office.test\",\"password\":\"" + PASSWORD + "\"}", null);
        assertEquals(200, reg.code, reg.body);
        String user = field(reg.body, "username");
        Answer login = http("POST", "/login", "application/x-www-form-urlencoded",
                "username=" + enc(user) + "&password=" + enc(PASSWORD), null);
        assertTrue(login.cookie != null, "no session for " + user + ": " + login.code);
        String verifier = "e2e-verifier-" + name + "-0123456789abcdefghijklmnopqrstuvwxyz";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        Answer auth = http("GET", "/oauth2/authorize?response_type=code&client_id=" + OfficeServer.CLIENT_ID
                + "&redirect_uri=" + enc(REDIRECT) + "&scope=openid%20profile&state=s&nonce=n&code_challenge="
                + challenge + "&code_challenge_method=S256", null, null, login.cookie);
        String loc = auth.location;
        assertTrue(loc != null && loc.indexOf("code=") >= 0, "no code: " + auth.code + " " + loc);
        int at = loc.indexOf("code=") + 5;
        int end = loc.indexOf('&', at);
        String code = loc.substring(at, end < 0 ? loc.length() : end);
        Answer tok = http("POST", "/oauth2/token", "application/x-www-form-urlencoded",
                "grant_type=authorization_code&code=" + code + "&redirect_uri=" + enc(REDIRECT)
                        + "&code_verifier=" + verifier + "&client_id=" + OfficeServer.CLIENT_ID, null);
        String token = field(tok.body, "access_token");
        assertTrue(token != null, "no token: " + tok.body);
        return new String[]{user, token};
    }

    static ServerStorageProvider client(DeviceIdentity id, KeyPins pins) {
        return new ServerStorageProvider(new DocumentApiImpl(base),
                new E2eeClient(id, new KeyApiExchange(new KeyApiImpl(base), id.getMember()), pins));
    }

    static void refused(ServerStorageProvider p, String id) {
        try {
            p.load(id);
            fail("expected the load to be refused");
        } catch (IOException expected) {
            assertTrue(expected.getMessage() != null);
        }
    }

    static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /// Fifty approved devices make a chain far past one MySQL TEXT column; it goes
    /// through the real KeyApi and comes back whole, so the last device is trusted
    /// and a peer still shares with the account.
    @Test
    public void aFiftyDeviceChainRoundTripsThroughTheRealKeyApi() throws Exception {
        String[] d = account("dana");
        String[] e = account("erin");
        current = d[1];
        ServerStorageProvider first = client(DeviceIdentity.generate(d[0]), new KeyPins());
        assertEquals(ServerStorageProvider.DEVICE_FIRST, first.deviceSetup());
        ServerStorageProvider last = first;
        for (int i = 1; i < 50; i++) {
            last = client(DeviceIdentity.generate(d[0]), new KeyPins());
            assertEquals(ServerStorageProvider.DEVICE_WAITING, last.deviceSetup());
            assertTrue(first.approvePendingDevice(last.ownApprovalCode()), "device " + i);
        }
        assertEquals(ServerStorageProvider.DEVICE_TRUSTED, last.deviceSetup());
        String bundle = new KeyApiExchange(new KeyApiImpl(base), d[0]).own();
        assertTrue(bundle.length() > 300 * 1024, "chain of " + bundle.length());
        current = e[1];
        ServerStorageProvider erin = client(DeviceIdentity.generate(e[0]), new KeyPins());
        String id = erin.save(null, TITLE, utf8(MARKER));
        assertEquals(ServerStorageProvider.SHARED, erin.shareWith(id, d[0], "editor"));
        current = d[1];
        assertArrayEquals(utf8(MARKER), last.load(id));
    }

    @Test
    public void twoClientsShareConvergeAndRevokeWithoutTheServerSeeingContent() throws Exception {
        String[] a = account("alice");
        String[] b = account("bob");
        DeviceIdentity aliceId = DeviceIdentity.generate(a[0]);
        DeviceIdentity bobId = DeviceIdentity.generate(b[0]);
        ServerStorageProvider alice = client(aliceId, new KeyPins());
        ServerStorageProvider bob = client(bobId, new KeyPins());

        current = a[1];
        String id = alice.save(null, TITLE, utf8(MARKER));
        assertTrue(alice.isEndToEnd(id), "a new document is end-to-end encrypted");
        assertEquals(ServerStorageProvider.NO_KEYS, alice.shareWith(id, b[0], "editor"));
        current = b[1];
        bob.list(); // publishes bob's device keys
        refused(bob, id);
        current = a[1];
        assertEquals(ServerStorageProvider.SHARED, alice.shareWith(id, b[0], "editor"));

        current = b[1];
        assertArrayEquals(utf8(MARKER), bob.load(id));
        assertEquals(TITLE, titleIn(bob, id), "a member's list decrypts the title");
        byte[] edited = utf8(MARKER + " edited by bob");
        bob.save(id, TITLE, edited);
        current = a[1];
        assertArrayEquals(edited, alice.load(id), "both clients converge on one content");

        // the positive control: a document the server is allowed to read
        String control = alice.save(null, "Control", utf8("x"));
        alice.setServerProcessing(control, "Control", true, utf8(CONTROL));

        // unshare rotates the key; new content is sealed under a key bob never got.
        // The server's 403 would refuse bob too, so the load is checked again below
        // against the rotated content.
        alice.unshareWith(id, b[0]);
        byte[] after = utf8(MARKER + " after revocation");
        assertEquals(TITLE, titleIn(client(aliceId, new KeyPins()), id),
                "the title re-sealed under the rotated key opens on a fresh client");
        assertArrayEquals(edited, client(aliceId, new KeyPins()).load(id),
                "the content opens under the rotated key before any new save");
        assertArrayEquals(edited, alice.load(id), "and on the client that rotated it");
        alice.save(id, TITLE, after);
        assertArrayEquals(after, client(aliceId, new KeyPins()).load(id));
        current = b[1];
        refused(bob, id);
        current = a[1];

        // On a server database the rows are not in dir: OFFICE_E2E_DATABASE_DUMP is a
        // command that prints the whole database (pg_dump, mysqldump), dumped into
        // dir so the same scan covers it.
        String dump = System.getenv("OFFICE_E2E_DATABASE_DUMP");
        if (dump != null && dump.length() > 0) {
            Process p = new ProcessBuilder("bash", "-c", dump)
                    .redirectOutput(new File(dir, "database.dump")).redirectErrorStream(false).start();
            assertEquals(0, p.waitFor(), "the database dump command failed: " + dump);
        }
        assertTrue(scan(dir, CONTROL), "the scan must find the server-processed control, or it proves nothing");
        assertTrue(!scan(dir, MARKER) && !scan(dir, "E2EE-PLAINTEXT"),
                "the backend's database or blob storage holds end-to-end encrypted plaintext");
    }

    static String titleIn(ServerStorageProvider p, String id) throws IOException {
        for (com.codenameone.office.storage.FileEntry f : p.list()) {
            if (id.equals(f.getId())) {
                return f.getTitle();
            }
        }
        return null;
    }

    /// Whether any file under `root` (the database, its -wal/-shm and every blob)
    /// holds `text` as raw bytes or as base64 at any of the three alignments.
    static boolean scan(File root, String text) throws IOException {
        File[] files = root.listFiles();
        if (files == null) {
            return false;
        }
        List<byte[]> needles = new ArrayList<byte[]>();
        needles.add(utf8(text));
        for (int shift = 0; shift < 3; shift++) {
            byte[] padded = utf8("xxx".substring(0, shift) + text);
            String b64 = Base64.getEncoder().encodeToString(padded);
            // drop the characters touched by the prefix and the trailing partial group
            int from = shift == 0 ? 0 : 4;
            int to = b64.length() - 4;
            needles.add(utf8(b64.substring(from, to)));
        }
        for (File f : files) {
            if (f.isDirectory()) {
                if (scan(f, text)) {
                    return true;
                }
                continue;
            }
            byte[] data = Files.readAllBytes(f.toPath());
            for (byte[] n : needles) {
                if (contains(data, n)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean contains(byte[] hay, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= hay.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (hay[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}
