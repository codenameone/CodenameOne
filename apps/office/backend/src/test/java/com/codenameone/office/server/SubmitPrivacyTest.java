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
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.policy.Dlp;
import com.codenameone.office.server.workflow.SubmitTarget;
import com.codenameone.office.server.workflow.SubmitTargetRepository;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Every submission, whatever its target, passes the label and DLP guards, and
/// DLP reads an exported Office file through its XML rather than its zipped bytes.
@BackendTest
class SubmitPrivacyTest {
    private static final String ADMIN = "root-submit@office.test";
    private static final String CARD_RUNS = "<w:document><w:body><w:p><w:r><w:t>Card 4111 1111</w:t></w:r>"
            + "<w:r><w:t> 1111 1111</w:t></w:r></w:p></w:body></w:document>";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private SubmitTargetRepository targets;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    static byte[] docx(String documentXml) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("word/document.xml"));
            zip.write(documentXml.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private String submit(String doc, byte[] file) {
        return "{\"targetId\":\"" + target + "\",\"documentId\":\"" + doc + "\",\"fileName\":\"a.docx\","
                + "\"contentType\":\"application/octet-stream\",\"data\":\""
                + Base64.getEncoder().encodeToString(file) + "\"}";
    }

    private String target;

    /// Whether a submission got past the guards to its target, which here is unreachable.
    private boolean passesGuards(MockRequestBuilder request) {
        try {
            return status(mvc, request) != 403;
        } catch (Exception unreachable) {
            return true;
        }
    }

    @Test
    void aSubmissionIsScannedAndARestrictedDocumentNeverLeaves() throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), "{\"preset\":\"custom\","
                + "\"studentGroup\":\"students\",\"studentPublicLinks\":true,\"studentAi\":\"server\","
                + "\"staffAi\":\"cloud\",\"studentExport\":true,\"studentPrint\":true,\"watermark\":false,"
                + "\"dlp\":\"block\",\"minimalProfile\":false,\"classOnlyNearby\":false,"
                + "\"staffViewSubmissions\":false,\"student\":false}"))));
        SubmitTarget t = new SubmitTarget();
        target = Ids.next();
        t.setId(target);
        t.setKind("webhook");
        t.setName("Nowhere");
        t.setUrl("http://127.0.0.1:9/x");
        t.setSecret("");
        t.setIssuer("");
        t.setClientId("");
        t.setJwksUri("");
        targets.insert(t);
        String alice = Http.account(accounts, "alice-submit");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Essay\",\"data\":\"" + Base64.getEncoder().encodeToString(
                        "plain words".getBytes(StandardCharsets.ISO_8859_1)) + "\"}"), alice)));
        String doc = String.valueOf(made.get("id"));

        // the card is split across two runs inside a zipped part: only the XML text shows it
        assertEquals(403, status(mvc, as(json(post("/api/submit"), submit(doc, docx(CARD_RUNS))), alice)));
        // a clean file gets as far as the (unreachable) target
        byte[] clean = docx("<w:p><w:r><w:t>hello</w:t></w:r></w:p>");
        assertTrue(passesGuards(as(json(post("/api/submit"), submit(doc, clean)), alice)));
        // a stranger hands in nothing against her document, and learns nothing of its label
        String bob = Http.account(accounts, "bob-submit");
        assertEquals(404, status(mvc, as(json(post("/api/submit"), submit(doc, clean)), bob)));
        assertEquals(200, status(mvc, as(json(put("/api/documents/" + doc + "/label"),
                "{\"value\":\"Restricted\"}"), alice)));
        assertEquals(403, status(mvc, as(json(post("/api/submit"), submit(doc, clean)), alice)));
        assertEquals(404, status(mvc, as(json(post("/api/submit"), submit(doc, clean)), bob)));
    }

    @Test
    void ooxmlTextIsReadFromThePartsAndRunsJoin() throws Exception {
        String text = Dlp.fileText(docx(CARD_RUNS));
        assertTrue(text.contains("4111 1111 1111 1111"), text);
        assertEquals("a payment card number", Dlp.scan(text));
        assertNull(Dlp.scan(Dlp.fileText(docx("<w:p><w:t>a</w:t></w:p><w:p><w:t>b</w:t></w:p>"))));
    }
}
