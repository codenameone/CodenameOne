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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.backend.Config;
import com.codename1.backend.HttpServer;
import com.codename1.backend.security.AnonymousAuthenticationToken;
import com.codename1.backend.security.Authentication;
import com.codename1.backend.security.SecurityContext;
import com.codename1.backend.security.SecurityContextHolder;
import com.codename1.backend.security.SimpleGrantedAuthority;
import com.codename1.backend.security.UsernamePasswordAuthenticationToken;
import com.codename1.backend.sync.Fixture.Check;
import com.codename1.backend.sync.Fixture.Job;
import com.codename1.orm.session.Session;
import com.codename1.impl.orm.sync.SyncCodec;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// Who the address answers, and what.
class SyncEndpointTest {
    private Fixture db;
    private SyncEndpoint endpoint;

    @BeforeEach
    void open() throws Exception {
        db = new Fixture("SQLITE");
        endpoint = SyncEndpoint.fromConfig(Config.of(new Properties(), null), db.entities, new Fixture.Rules());
    }

    @AfterEach
    void close() throws Exception {
        SecurityContextHolder.clearContext();
        try {
            cleanedUp();
        } finally {
            db.close();
        }
    }

    /// Waits for the clean-up that a request starts.
    private static void cleanedUp() throws Exception {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if ("cn1-sync-prune".equals(thread.getName())) {
                thread.join(60000);
                assertFalse(thread.isAlive(), "The clean-up does not end");
            }
        }
    }

    /// Nobody waits for it, and it is done once a day, also by another server.
    @Test
    void aRequestStartsTheCleanUp() throws Exception {
        SyncFiles files = new SyncFiles(db.entities);
        String unused = files.store(new byte[] {1, 2, 3, 4});
        String recent = files.store(new byte[] {5, 6});
        age(unused);
        as(user("ann"));
        // The first one counts from here on.
        sync();
        assertEquals(4, files.read(unused).length);
        set("UPDATE cn1_sync_scope SET seq = 1 WHERE scope = ?", SyncLog.OWN + "pruned");
        sync();
        assertNull(files.read(unused));
        assertEquals(2, files.read(recent).length);
        age(recent);
        sync();
        assertEquals(2, files.read(recent).length);
    }

    /// A request to a server that has just started.
    private void sync() throws Exception {
        open("cn1.sync.keepDays", "1");
        assertEquals(200, send("POST", "/sync", "{}".getBytes("UTF-8")).getStatus());
        cleanedUp();
    }

    private void age(String ref) throws Exception {
        set("UPDATE cn1_sync_file SET created = 1 WHERE ref = ?", ref);
    }

    private void set(String statement, String key) throws Exception {
        db.write(s -> assertEquals(1, s.sqlAccess().execute(statement, new Object[] {key})));
    }

    private static void as(Authentication who) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(who);
        SecurityContextHolder.setContext(context);
    }

    private static Authentication user(String name) {
        return UsernamePasswordAuthenticationToken.authenticated(name, null,
                Collections.singletonList(new SimpleGrantedAuthority("USER")));
    }

    private HttpServer.Response send(String method, String target, byte[] body) throws Exception {
        return endpoint.handle(HttpServer.Request.of(method, target, null, body));
    }

    private HttpServer.Response file(String method, String ref, String query, byte[] body) throws Exception {
        return file(method, ref, null, query, body);
    }

    private HttpServer.Response file(String method, String ref, String user, String query, byte[] body)
            throws Exception {
        Map<String, String> headers = new java.util.HashMap<String, String>();
        headers.put(SyncCodec.FILE_HEADER, ref);
        if (user != null) {
            headers.put(SyncCodec.USER_HEADER, SyncCodec.mark(user));
        }
        return endpoint.handle(HttpServer.Request.of(method, "/sync/file?" + query, headers, body));
    }

    @Test
    void onlyASignedInUserIsAnswered() throws Exception {
        byte[] body = "{}".getBytes("UTF-8");
        assertNull(send("POST", "/other", body));
        assertEquals(401, send("POST", "/sync", body).getStatus());
        as(new AnonymousAuthenticationToken("key", "anonymousUser",
                Collections.singletonList(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertEquals(401, send("POST", "/sync", body).getStatus());
        assertEquals(401, send("GET", "/sync/file?at=0", null).getStatus());
        as(user(""));
        assertEquals(401, send("POST", "/sync", body).getStatus());
        as(user("ann"));
        assertEquals(200, send("POST", "/sync", body).getStatus());
        assertEquals(400, send("POST", "/sync", null).getStatus());
        assertEquals(409, send("POST", "/sync", "{\"user\":\"bob\"}".getBytes("UTF-8")).getStatus());
    }

    private static Map<?, ?> headers(HttpServer.Response response) throws Exception {
        java.lang.reflect.Field field = HttpServer.Response.class.getDeclaredField("extraHeaders");
        field.setAccessible(true);
        return (Map<?, ?>) field.get(response);
    }

    private static String text(HttpServer.Response response) throws Exception {
        return new String(response.getBody(), "UTF-8");
    }

    /// A row of ann's that refers to a file.
    private void refer(String ref) throws IOException {
        db.write(s -> {
            Job job = new Job();
            job.id = "j1";
            job.tech = "ann";
            s.persist(job);
            Check check = new Check();
            check.id = "c1";
            check.job = "j1";
            check.photo = ref;
            s.persist(check);
        });
    }

    /// A device asks with an empty part how much of a file there is.
    @Test
    void anEmptyPartAsksHowMuchThereIs() throws Exception {
        byte[] content = {1, 2, 3, 4};
        String ref = new SyncFiles(db.entities).store(content);
        refer(ref);
        as(user("ann"));
        HttpServer.Response response = file("PUT", ref, "at=4", null);
        assertEquals(200, response.getStatus());
        assertEquals("4", text(response));
        response = file("GET", ref, "at=1", null);
        assertEquals(200, response.getStatus());
        assertEquals("application/octet-stream", response.getContentType());
        assertArrayEquals(new byte[] {2, 3, 4}, response.getBody());
        assertEquals("no-store", headers(response).get("Cache-Control"));
        response = send("GET", "/sync/file?at=1", null);
        assertEquals(404, response.getStatus());
        assertEquals("no-store", headers(response).get("Cache-Control"));
        assertEquals("No such file", text(response));
        assertEquals(200, file("GET", ref, "ann", "at=0", null).getStatus());
        as(user("bob"));
        // Queued by ann's device, sent when bob had signed in there.
        assertEquals(409, file("GET", ref, "ann", "at=0", null).getStatus());
        assertEquals(409, file("PUT", ref, "ann", "at=0", content).getStatus());
        assertEquals(404, file("GET", ref, "at=0", null).getStatus());
        response = file("PUT", ref, "at=4", null);
        assertEquals(404, response.getStatus());
        // A device goes by the words.
        assertEquals("No row of yours refers to this file", text(response));
    }

    @Test
    void aFileThatIsTooLargeIsRefusedInWords() throws Exception {
        open("cn1.sync.maxFileMegabytes", "1");
        as(user("ann"));
        String large = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.1048577";
        refer(large);
        HttpServer.Response response = file("PUT", large, "at=0", new byte[10]);
        assertEquals(413, response.getStatus());
        assertEquals("The file is larger than this server takes", text(response));
        assertEquals(405, file("POST", large, "at=0", new byte[10]).getStatus());
        assertEquals(405, file("DELETE", large, "", null).getStatus());
        assertEquals("GET, PUT", headers(file("DELETE", large, "at=0", null)).get("Allow"));
        assertEquals(405, send("GET", "/sync", null).getStatus());
        assertEquals("POST", headers(send("GET", "/sync", null)).get("Allow"));
        assertEquals(400, file("GET", large, "", null).getStatus());
    }

    /// A device gives a file up after 413, so a part that is too large is not one.
    @Test
    void aPartThatIsTooLargeIsNotAFileThatIs() throws Exception {
        String ref = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.2000000";
        refer(ref);
        as(user("ann"));
        assertEquals(400, file("PUT", ref, "at=0", new byte[SyncFiles.MAX_PART + 1]).getStatus());
        HttpServer.Response small = file("PUT", ref, "at=0", new byte[SyncFiles.MIN_PART - 1]);
        assertEquals(400, small.getStatus());
        assertTrue(text(small).startsWith("A part of a file has "), text(small));
        assertEquals(200, file("PUT", ref, "at=0", new byte[SyncFiles.MAX_PART]).getStatus());
    }

    @Test
    void whatIsNoRequestIsRefused() throws Exception {
        as(user("ann"));
        for (String body : new String[] {"", "{", "[]", "1", "null", "\"x\"", "{} {}"}) {
            assertEquals(400, send("POST", "/sync", body.getBytes("UTF-8")).getStatus(), body);
        }
        char[] name = new char[SyncLog.MAX_NAME + 1];
        java.util.Arrays.fill(name, 'n');
        as(user(new String(name)));
        assertEquals(400, send("POST", "/sync", "{}".getBytes("UTF-8")).getStatus());
        as(user("ann "));
        assertEquals(400, send("POST", "/sync", "{}".getBytes("UTF-8")).getStatus());
        as(user(new String(name, 0, SyncLog.MAX_NAME)));
        assertEquals(200, send("POST", "/sync", "{}".getBytes("UTF-8")).getStatus());
    }

    @Test
    void contentThatIsNotWhatItsReferenceSaysIsRefused() throws Exception {
        SyncFiles files = new SyncFiles(db.entities);
        String ref = files.store(new byte[] {1, 2, 3, 4});
        assertEquals(1, db.forget(ref));
        refer(ref);
        as(user("ann"));
        assertEquals(422, file("PUT", ref, "at=0", new byte[] {4, 3, 2, 1}).getStatus());
        assertEquals("4", text(file("PUT", ref, "at=0", new byte[] {1, 2, 3, 4})));
    }

    @Test
    void settingsAreTakenOrRefused() throws Exception {
        open("cn1.sync.path", "/api/sync");
        assertNull(send("POST", "/sync", new byte[0]));
        assertEquals(401, send("POST", "/api/sync", new byte[0]).getStatus());
        assertEquals(401, send("GET", "/api/sync/file?at=0", null).getStatus());
        open("cn1.sync.path", "/api/sync/");
        assertEquals(401, send("POST", "/api/sync", new byte[0]).getStatus());
        assertEquals(401, send("GET", "/api/sync/file?at=0", null).getStatus());
        for (String path : new String[] {"sync", "/", "//", "/sync?x", "/sync#x"}) {
            assertThrows(IOException.class, () -> open("cn1.sync.path", path), path);
        }
        assertThrows(IOException.class, () -> open("cn1.sync.keepDays", "0"));
        assertThrows(IOException.class, () -> open("cn1.sync.maxFileMegabytes", "0"));
    }

    private void open(String setting, String value) throws IOException {
        Properties settings = new Properties();
        settings.setProperty(setting, value);
        endpoint = SyncEndpoint.fromConfig(Config.of(settings, null), db.entities, new Fixture.Rules());
    }
}
