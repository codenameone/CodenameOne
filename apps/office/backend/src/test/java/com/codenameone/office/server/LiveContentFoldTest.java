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

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Edits made in a live session reach the stored content: a public link, a plain
/// content read and the scheduled fold all see them, while an end-to-end encrypted
/// document, which the server cannot read, is left exactly as its owner wrote it.
@BackendTest
class LiveContentFoldTest {
    private static final String ADMIN = "root-fold@office.test";
    private static final String OPEN_POLICY = "{\"orgName\":\"\",\"logoUrl\":\"\",\"logoData\":\"\","
            + "\"primaryColor\":\"\",\"accentColor\":\"\",\"fontFamily\":\"\",\"sharing\":\"open\","
            + "\"allowedDomains\":\"\",\"publicLinks\":true,\"macros\":\"allowed\",\"ai\":\"any\","
            + "\"aiEndpoint\":\"\",\"endToEndDefault\":false,\"retentionDays\":0,\"legalHold\":false,"
            + "\"residency\":\"\"}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository repository;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    /// A minimal Office file: a manifest and its root part.
    private static String officeFile() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("manifest.txt"));
            zip.write("title Notes\nroot document\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("parts/root"));
            zip.write("the text as first uploaded".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static Map<String, String> entries(String base64) throws Exception {
        Map<String, String> out = new HashMap<String, String>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n = zip.read(buf); n > 0; n = zip.read(buf)) {
                    b.write(buf, 0, n);
                }
                out.put(e.getName(), new String(b.toByteArray(), StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    /// The text a stored Office file opens with, through its collaborative state.
    private static String opened(String base64) throws Exception {
        String snapshot = entries(base64).get("collab.snapshot");
        assertNotNull(snapshot, "the stored file carries the live session");
        return CollabDocument.fromSnapshot("reader", snapshot).getText("t").toString();
    }

    /// Operations as a live session sends them, typing `text` and then `more`.
    private static List<String> session(String text, String more) {
        CollabDocument doc = new CollabDocument("alice");
        List<Op> ops = new ArrayList<Op>();
        doc.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                ops.add(op);
            }
        });
        doc.getText("t").insert(0, text);
        List<String> out = new ArrayList<String>();
        out.add(OpCodec.encodeAll(new ArrayList<Op>(ops)));
        ops.clear();
        doc.getText("t").insert(text.length(), more);
        out.add(OpCodec.encodeAll(ops));
        return out;
    }

    @Test
    void aLinkAndAPlainReadGetTheLiveEdits() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        String alice = Http.account(accounts, "alice-fold");
        String id = documents.create(alice, "Notes", officeFile(), false).id();
        Map link = Json.parseObject(Http.body(mvc, as(json(post("/api/documents/" + id + "/links"),
                "{\"role\":\"reader\",\"expiresInSeconds\":0}"), alice)));
        String token = (String) link.get("token");
        List<String> typed = session("Hello", " world");

        documents.appendOps(id, typed.get(0));
        Map viaLink = Json.parseObject(Http.body(mvc, get("/link/" + token)));
        assertEquals("Hello", opened((String) viaLink.get("data")));
        // the parts are kept as they were; the app opens the file from its live state
        assertEquals("the text as first uploaded", entries((String) viaLink.get("data")).get("parts/root"));

        documents.appendOps(id, typed.get(1));
        Map plain = Json.parseObject(Http.body(mvc, as(get("/api/documents/" + id + "/content"), alice)));
        assertEquals("Hello world", opened((String) plain.get("data")));
        assertEquals("Hello world", opened((String) Json.parseObject(Http.body(mvc, get("/link/" + token)))
                .get("data")));
        // folded: the log is empty and a late joiner starts from the snapshot
        assertEquals("", documents.log(id));
        assertEquals("Hello world",
                CollabDocument.fromSnapshot("late", documents.snapshot(id)).getText("t").toString());
    }

    @Test
    void theScheduledFoldWritesTheStoredRow() throws Exception {
        String alice = Http.account(accounts, "alice-idle");
        String id = documents.create(alice, "Idle", officeFile(), false).id();
        List<String> typed = session("Quiet", " edits");
        documents.appendOps(id, typed.get(0) + typed.get(1));
        assertNull(entries(repository.findById(id).getData()).get("collab.snapshot"));
        assertTrue(documents.foldIdle() >= 1);
        assertEquals("Quiet edits", opened(repository.findById(id).getData()));
        assertEquals("", repository.findById(id).getOps());
        // nothing new: nothing rewritten
        String data = repository.findById(id).getData();
        documents.fold(id);
        assertEquals(data, repository.findById(id).getData());
    }

    @Test
    void anEndToEndDocumentIsNeverFolded() throws Exception {
        String alice = Http.account(accounts, "alice-sealed");
        String data = Base64.getEncoder().encodeToString("E1\tsealed-content".getBytes(StandardCharsets.UTF_8));
        String id = documents.create(alice, "E1\tsealed-title", data, true).id();
        String line = "E1\t1@alice\tciphertext\n";
        assertEquals(line, documents.appendOps(id, line));
        documents.foldIdle();
        documents.fold(id);
        Map plain = Json.parseObject(Http.body(mvc, as(get("/api/documents/" + id + "/content"), alice)));
        assertEquals(data, plain.get("data"));
        assertEquals(line, documents.log(id), "the sealed log is kept whole for the members");
    }
}
