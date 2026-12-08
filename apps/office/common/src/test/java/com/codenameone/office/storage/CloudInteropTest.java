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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Opening and saving Google Docs and Office 365 files in place, and the revision
/// checks that turn a remote change into a conflict instead of an overwrite.
public class CloudInteropTest {
    private static final class Fake implements Http {
        final List<String> calls = new ArrayList<String>();
        final List<byte[]> bodies = new ArrayList<byte[]>();
        final List<Map<String, String>> headers = new ArrayList<Map<String, String>>();
        final List<Reply> replies = new ArrayList<Reply>();

        Fake answer(int status, String body) throws IOException {
            replies.add(new Reply(status, body.getBytes("UTF-8")));
            return this;
        }

        @Override
        public Reply send(String method, String url, Map<String, String> h, byte[] body) {
            calls.add(method + " " + url);
            bodies.add(body);
            headers.add(h);
            return replies.remove(0);
        }
    }

    private static final CloudProvider.TokenSource TOKEN = () -> "tok";

    @Test
    public void driveListsGoogleDocsMarkedAndExportsThem() throws IOException {
        Fake f = new Fake().answer(200, "{\"files\":[{\"id\":\"g1\",\"name\":\"Budget\","
                + "\"mimeType\":\"application/vnd.google-apps.spreadsheet\"}]}")
                .answer(200, "{\"id\":\"g1\",\"mimeType\":\"application/vnd.google-apps.spreadsheet\",\"version\":\"7\"}")
                .answer(200, "XLSX");
        GoogleDriveProvider p = new GoogleDriveProvider(f, TOKEN);
        List<FileEntry> l = p.list();
        assertTrue(f.calls.get(0).contains(enc("application/vnd.google-apps.document")), f.calls.get(0));
        assertEquals("Google", l.get(0).getNativeSuite());
        assertEquals("xlsx", l.get(0).getFormat());
        assertEquals("Budget", l.get(0).getTitle());
        assertArrayEquals("XLSX".getBytes("UTF-8"), p.load("g1"));
        assertTrue(f.calls.get(2).startsWith("GET https://www.googleapis.com/drive/v3/files/g1/export?mimeType="
                + enc("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")), f.calls.get(2));
        assertEquals("7", p.getRevision("g1"));
    }

    @Test
    public void aGoogleDocSavesBackIntoTheSameNativeFile() throws IOException {
        Fake f = new Fake()
                .answer(200, "{\"id\":\"d1\",\"mimeType\":\"application/vnd.google-apps.document\",\"version\":\"3\"}")
                .answer(200, "DOCX")
                .answer(200, "{\"version\":\"3\"}")
                .answer(200, "{\"id\":\"d1\",\"version\":\"4\"}");
        GoogleDriveProvider p = new GoogleDriveProvider(f, TOKEN);
        p.load("d1");
        assertEquals("d1", p.saveAs("d1", "Plan.docx", new byte[] {1}));
        assertTrue(f.calls.get(3).startsWith("PATCH https://www.googleapis.com/upload/drive/v3/files/d1?"), f.calls.get(3));
        String body = new String(f.bodies.get(3), "UTF-8");
        assertTrue(body.contains("{\"name\":\"Plan\"}"), body);
        assertFalse(body.contains("\"mimeType\""), body);
        assertEquals("4", p.getRevision("d1"));
    }

    @Test
    public void aGoogleDocChangedRemotelyIsAConflictAndIsNotOverwritten() throws IOException {
        Fake f = new Fake()
                .answer(200, "{\"id\":\"d1\",\"mimeType\":\"application/vnd.google-apps.document\",\"version\":\"3\"}")
                .answer(200, "DOCX")
                .answer(200, "{\"version\":\"5\"}");
        GoogleDriveProvider p = new GoogleDriveProvider(f, TOKEN);
        p.load("d1");
        assertThrows(RevisionConflictException.class, () -> p.saveAs("d1", "Plan.docx", new byte[] {1}));
        assertEquals(3, f.calls.size());

        // keep mine: the next save skips the check
        f.answer(200, "{\"id\":\"d1\",\"version\":\"6\"}");
        p.overwriteNextSave("d1");
        p.saveAs("d1", "Plan.docx", new byte[] {1});
        assertTrue(f.calls.get(3).startsWith("PATCH"), f.calls.get(3));
    }

    @Test
    public void oneDriveSendsTheLoadedETagAndA412IsAConflict() throws IOException {
        Fake f = new Fake().answer(200, "{\"id\":\"i1\",\"eTag\":\"\\\"{E1},1\\\"\"}")
                .answer(200, "DOCX")
                .answer(200, "{\"id\":\"i1\",\"eTag\":\"\\\"{E1},2\\\"\"}")
                .answer(412, "{\"error\":{\"code\":\"resourceModified\"}}");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        p.load("i1");
        p.save("i1", "Report", new byte[] {1});
        assertEquals("\"{E1},1\"", f.headers.get(2).get("If-Match"));
        assertEquals("\"{E1},2\"", p.getRevision("i1"));
        f.headers.clear();
        assertThrows(RevisionConflictException.class, () -> p.save("i1", "Report", new byte[] {2}));
        assertEquals("\"{E1},2\"", f.headers.get(0).get("If-Match"));

        f.answer(200, "{\"id\":\"i1\",\"eTag\":\"\\\"{E1},4\\\"\"}");
        p.overwriteNextSave("i1");
        p.save("i1", "Report", new byte[] {2});
        assertNull(f.headers.get(1).get("If-Match"));
    }

    @Test
    public void aSharePointFileIsAddressedInItsOwnDrive() throws IOException {
        Fake f = new Fake().answer(200, "{\"value\":[]}")
                .answer(200, "{\"value\":[{\"id\":\"x\",\"name\":\"Deck.pptx\",\"remoteItem\":{\"id\":\"R9\","
                        + "\"parentReference\":{\"driveId\":\"b!D\"}}}]}")
                .answer(200, "{\"id\":\"R9\",\"eTag\":\"e\"}")
                .answer(200, "PPTX");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        List<FileEntry> l = p.list();
        assertEquals("b!D|R9", l.get(0).getId());
        p.load("b!D|R9");
        assertEquals("GET https://graph.microsoft.com/v1.0/drives/" + enc("b!D") + "/items/R9/content", f.calls.get(3));
    }

    @Test
    public void recentFilesSurviveARefreshAndAnOldTokenStillListsTheAppFolder() throws IOException {
        String recent = "{\"value\":[{\"id\":\"r1\",\"name\":\"Notes.docx\"}]}";
        Fake f = new Fake().answer(200, "{\"value\":[]}").answer(200, recent)
                .answer(200, "{\"value\":[]}").answer(200, recent)
                .answer(200, "{\"value\":[{\"id\":\"a1\",\"name\":\"Mine.cn1office\"}]}").answer(403, "{}");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        assertEquals(1, p.list().size());
        assertEquals(1, p.list().size());
        assertEquals("a1", p.list().get(0).getId());
    }

    private static String enc(String s) {
        return com.codename1.io.Util.encodeUrl(s);
    }
}
