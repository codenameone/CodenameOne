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
package com.codenameone.office.storage;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The cloud providers against recorded service answers: what they send and how they
/// read what comes back.
public class CloudProviderTest {
    private static final class Fake implements Http {
        final List<String> calls = new ArrayList<String>();
        final List<byte[]> bodies = new ArrayList<byte[]>();
        final List<Reply> replies = new ArrayList<Reply>();
        String auth;

        Fake answer(int status, String body) throws IOException {
            replies.add(new Reply(status, body.getBytes("UTF-8")));
            return this;
        }

        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) {
            calls.add(method + " " + url);
            bodies.add(body);
            auth = headers.get("Authorization");
            return replies.remove(0);
        }
    }

    private static final CloudProvider.TokenSource TOKEN = new CloudProvider.TokenSource() {
        @Override
        public String token() {
            return "tok";
        }
    };

    @Test
    public void driveListsOnlySuiteFilesNewestFirst() throws IOException {
        Fake f = new Fake().answer(200, "{\"files\":[{\"id\":\"a\",\"name\":\"Plan.cn1office\","
                + "\"modifiedTime\":\"2026-11-27T10:15:30.123Z\"}]}");
        List<FileEntry> l = new GoogleDriveProvider(f, TOKEN).list();
        assertEquals(1, l.size());
        assertEquals("Plan", l.get(0).getTitle());
        assertEquals(1795774530123L, l.get(0).getModified());
        assertTrue(f.calls.get(0).contains("application%2Fvnd.codenameone.office"), f.calls.get(0));
        assertEquals("Bearer tok", f.auth);
    }

    @Test
    public void driveCreatesThenUpdatesInPlace() throws IOException {
        Fake f = new Fake().answer(200, "{\"id\":\"new1\"}").answer(200, "{\"id\":\"new1\"}");
        GoogleDriveProvider p = new GoogleDriveProvider(f, TOKEN);
        String id = p.save(null, "Q\"4", new byte[] {1, 2, 3});
        assertEquals("new1", id);
        assertTrue(f.calls.get(0).startsWith("POST https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart"));
        String body = new String(f.bodies.get(0), "ISO-8859-1");
        assertTrue(body.contains("\"name\":\"Q\\\"4.cn1office\""), body);
        assertTrue(body.contains("\u0001\u0002\u0003"));
        assertEquals("new1", p.save(id, "Q4", new byte[] {4}));
        assertTrue(f.calls.get(1).startsWith("PATCH https://www.googleapis.com/upload/drive/v3/files/new1"));
    }

    @Test
    public void oneDriveFollowsPagesAndSkipsOtherFiles() throws IOException {
        Fake f = new Fake()
                .answer(200, "{\"value\":[{\"id\":\"1\",\"name\":\"Old.cn1office\",\"lastModifiedDateTime\":\"2026-01-01T00:00:00Z\"},"
                        + "{\"id\":\"2\",\"name\":\"notes.txt\"}],\"@odata.nextLink\":\"https://graph.microsoft.com/next\"}")
                .answer(200, "{\"value\":[{\"id\":\"3\",\"name\":\"New.cn1office\",\"lastModifiedDateTime\":\"2026-06-01T00:00:00Z\"}]}");
        f.answer(200, "{\"value\":[]}");
        List<FileEntry> l = new OneDriveProvider(f, TOKEN).list();
        assertEquals(2, l.size());
        assertEquals("New", l.get(0).getTitle());
        assertEquals("GET https://graph.microsoft.com/next", f.calls.get(1));
    }

    @Test
    public void oneDriveUploadsIntoTheAppFolder() throws IOException {
        Fake f = new Fake().answer(201, "{\"id\":\"X1\"}").answer(200, "{}");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        assertEquals("X1", p.save(null, "a/b", new byte[] {9}));
        assertTrue(f.calls.get(0).startsWith("PUT https://graph.microsoft.com/v1.0/me/drive/special/approot:/a_b.cn1office:/content"),
                f.calls.get(0));
        assertArrayEquals(new byte[] {9}, f.bodies.get(0));
    }

    @Test
    public void errorsAndMissingSignInThrow() throws IOException {
        Fake f = new Fake().answer(401, "{}");
        assertThrows(IOException.class, () -> new OneDriveProvider(f, TOKEN).load("1"));
        assertThrows(IOException.class, () -> new GoogleDriveProvider(f, () -> null).load("1"));
    }
}
