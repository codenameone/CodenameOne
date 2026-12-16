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

import com.codenameone.office.storage.BlobFolder.Blob;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Folders, sharing and incremental change feeds of the cloud providers, against
/// recorded service answers.
public class CloudFoldersTest {
    static final class Fake implements Http {
        final List<String> calls = new ArrayList<String>();
        final List<String> bodies = new ArrayList<String>();
        final List<Reply> replies = new ArrayList<Reply>();

        Fake answer(int status, String body) throws IOException {
            replies.add(new Reply(status, body.getBytes("UTF-8")));
            return this;
        }

        @Override
        public Reply send(String method, String url, Map<String, String> headers, byte[] body) throws IOException {
            calls.add(method + " " + url);
            bodies.add(body == null ? "" : new String(body, "UTF-8"));
            return replies.remove(0);
        }
    }

    private static final CloudProvider.TokenSource TOKEN = () -> "tok";

    @Test
    public void oneDriveFolderIdsCarryTheirDriveSoASharedFolderStillOpens() throws IOException {
        Fake f = new Fake().answer(200, "{\"value\":[{\"id\":\"a\",\"name\":\"Plans\",\"folder\":{},"
                + "\"parentReference\":{\"driveId\":\"D\"}},{\"id\":\"b\",\"name\":\"x.docx\"}]}")
                .answer(201, "{\"id\":\"n\",\"parentReference\":{\"driveId\":\"D\"}}")
                .answer(201, "{\"id\":\"s\",\"parentReference\":{\"driveId\":\"D\"}}");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        List<FileEntry> folders = p.listFolders(null);
        assertEquals(1, folders.size());
        assertEquals("D|a", folders.get(0).getId());
        assertEquals("D|n", p.createFolder("D|a", "Q4"));
        assertTrue(f.calls.get(1).startsWith("POST https://graph.microsoft.com/v1.0/drives/D/items/a/children"));
        assertEquals("D|s", p.saveInto("D|n", "Report.docx", new byte[] {1}));
        assertTrue(f.calls.get(2).startsWith("PUT https://graph.microsoft.com/v1.0/drives/D/items/n:/Report.docx:/content"),
                f.calls.get(2));
    }

    @Test
    public void oneDriveInvitesAndRemovesAcceptedAndPendingGrants() throws IOException {
        Fake f = new Fake().answer(200, "{\"value\":[]}")
                .answer(200, "{\"value\":[{\"id\":\"g1\",\"grantedToV2\":{\"user\":{\"email\":\"bob@example.com\"}}},"
                        + "{\"id\":\"g2\",\"invitation\":{\"email\":\"bob@example.com\"}},"
                        + "{\"id\":\"g3\",\"grantedToV2\":{\"user\":{\"email\":\"carol@example.com\"}}}]}")
                .answer(204, "").answer(204, "");
        OneDriveProvider p = new OneDriveProvider(f, TOKEN);
        p.share("D|fold", "bob@example.com");
        assertEquals("POST https://graph.microsoft.com/v1.0/drives/D/items/fold/invite", f.calls.get(0));
        assertTrue(f.bodies.get(0).contains("\"roles\":[\"write\"]"));
        assertEquals(2, p.unshare("D|fold", "bob@example.com"));
        assertTrue(f.calls.get(2).endsWith("/permissions/g1") && f.calls.get(3).endsWith("/permissions/g2"));
    }

    @Test
    public void accountsNameTheSignedInAddress() throws IOException {
        Fake f = new Fake().answer(200, "{\"mail\":null,\"userPrincipalName\":\"b@example.com\"}");
        assertEquals("b@example.com", new OneDriveProvider(f, TOKEN).account());
    }

    @Test
    public void oneDriveFolderFollowsTheDeltaLinkAndFallsBackToListingWhereRefused() throws IOException {
        Fake f = new Fake().answer(200, "{\"value\":[{\"id\":\"fold\",\"name\":\"relay\",\"folder\":{}},"
                + "{\"id\":\"1\",\"name\":\"a\"}],\"@odata.deltaLink\":\"https://graph/delta?token=x\"}")
                .answer(200, "{\"value\":[{\"id\":\"1\",\"deleted\":{}},{\"id\":\"2\",\"name\":\"b\"}],"
                        + "\"@odata.deltaLink\":\"https://graph/delta?token=y\"}");
        IncrementalFolder folder = new OneDriveProvider(f, TOKEN).folder("fold");
        Map<String, Blob> view = new HashMap<String, Blob>();
        folder.update(view);
        assertEquals("[a]", view.keySet().toString());
        folder.update(view);
        assertEquals("[b]", view.keySet().toString());
        assertEquals("GET https://graph/delta?token=x", f.calls.get(1));

        Fake w = new Fake().answer(400, "{\"error\":{\"code\":\"invalidRequest\"}}")
                .answer(200, "{\"value\":[{\"id\":\"7\",\"name\":\"k\"}]}");
        IncrementalFolder work = new OneDriveProvider(w, TOKEN).folder("D|fold");
        work.update(view);
        assertEquals("D|7", view.get("k").getId());
    }

    private static String enc(String s) {
        return CloudProvider.enc(s);
    }
}
