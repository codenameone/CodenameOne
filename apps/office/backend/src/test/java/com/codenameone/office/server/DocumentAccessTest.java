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
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.delete;
import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@BackendTest
class DocumentAccessTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private String create(String owner, String title) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"" + title + "\",\"data\":\"AAEC\"}"), owner)));
        assertEquals("owner", made.get("role"));
        return (String) made.get("id");
    }

    @Test
    void aDocumentIsItsOwnersAndNobodyElses() throws Exception {
        String alice = Http.account(accounts, "alice-access");
        String carol = Http.account(accounts, "carol-access");
        String id = create(alice, "Plan");
        String base = "/api/documents/" + id;

        assertEquals(200, status(mvc, as(get(base + "/content"), alice)));
        assertTrue(Http.body(mvc, as(get(base + "/content"), alice)).indexOf("AAEC") > 0);
        // Somebody it is not shared with cannot tell it exists.
        assertEquals(404, status(mvc, as(get(base + "/content"), carol)));
        assertEquals(404, status(mvc, as(json(put(base + "/content"), "{\"data\":\"\"}"), carol)));
        assertEquals(404, status(mvc, as(delete(base), carol)));
        assertEquals(404, status(mvc, as(get(base + "/shares"), carol)));
        assertEquals(404, status(mvc, as(post(base + "/ticket"), carol)));
        assertEquals(404, status(mvc, as(get("/api/documents/nothing-here/content"), alice)));
        assertEquals("[]", Http.body(mvc, as(get("/api/documents"), carol)).replace(" ", ""));
        // And nobody at all without a token.
        assertEquals(401, status(mvc, get("/api/documents")));
    }

    @Test
    void aReaderReadsAnEditorWritesOnlyTheOwnerShares() throws Exception {
        String alice = Http.account(accounts, "alice-roles");
        String bob = Http.account(accounts, "bob-roles");
        String carol = Http.account(accounts, "carol-roles");
        String id = create(alice, "Budget");
        String base = "/api/documents/" + id;

        assertEquals(200, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"" + bob + "\",\"role\":\"reader\"}"), alice)));
        List listed = (List) Json.parse(Http.body(mvc, as(get("/api/documents"), bob)));
        assertEquals(1, listed.size());
        assertEquals("reader", ((Map) listed.get(0)).get("role"));
        assertEquals(alice, ((Map) listed.get(0)).get("owner"));

        assertEquals(200, status(mvc, as(get(base + "/content"), bob)));
        assertEquals(403, status(mvc, as(json(put(base + "/content"), "{\"data\":\"\"}"), bob)));
        assertEquals(403, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"" + carol + "\",\"role\":\"reader\"}"), bob)));
        assertEquals(403, status(mvc, as(delete(base), bob)));
        assertEquals(200, status(mvc, as(post(base + "/ticket"), bob)));

        // An editor saves.
        assertEquals(200, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"" + bob + "\",\"role\":\"editor\"}"), alice)));
        assertEquals(200, status(mvc, as(json(put(base + "/content"),
                "{\"title\":\"Budget 2\",\"data\":\"AQID\"}"), bob)));
        assertTrue(Http.body(mvc, as(get(base + "/content"), alice)).indexOf("AQID") > 0);
        assertEquals(400, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"" + carol + "\",\"role\":\"admin\"}"), alice)));
        assertEquals(404, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"nobody@office.test\",\"role\":\"reader\"}"), alice)));

        // Taken back, it is gone again; deleted, it is gone for everyone.
        assertEquals(200, status(mvc, as(json(post(base + "/shares/remove"),
                "{\"username\":\"" + bob + "\"}"), alice)));
        assertEquals(404, status(mvc, as(get(base + "/content"), bob)));
        assertEquals(200, status(mvc, as(delete(base), alice)));
        assertEquals(404, status(mvc, as(get(base + "/content"), alice)));
    }

    @Test
    void signingUpAndInGivesATokenTheApiTakes() throws Exception {
        assertEquals(200, status(mvc, json(post("/api/account/register"),
                "{\"email\":\"Dana@Office.Test\",\"password\":\"" + Http.PASSWORD + "\"}")));
        assertEquals(409, status(mvc, json(post("/api/account/register"),
                "{\"email\":\"dana@office.test\",\"password\":\"" + Http.PASSWORD + "\"}")));
        assertEquals(400, status(mvc, json(post("/api/account/register"),
                "{\"email\":\"erin@office.test\",\"password\":\"short\"}")));
        String token = Http.token(mvc, "dana@office.test", Http.PASSWORD);
        assertEquals(200, status(mvc, get("/api/documents")
                .header("Host", Http.HOST).header("Authorization", "Bearer " + token)));
        assertTrue(Http.body(mvc, get("/api/me").header("Host", Http.HOST).header("Authorization", "Bearer " + token))
                .indexOf("dana@office.test") > 0);
    }

    @Test
    void theServerDescribesItselfToAnyone() throws Exception {
        Map info = Json.parseObject(Http.body(mvc, get("/.well-known/cn1-office")));
        assertEquals("Codename One Office", info.get("name"));
        assertTrue(String.valueOf(info.get("ws")).endsWith("/ws/doc"), info.toString());
        assertTrue(info.get("api") instanceof String);
        // the client ids and the model catalog are advertised only when configured
        assertTrue(!info.containsKey("googleClientId") && !info.containsKey("aiCatalog"), info.toString());
    }
}
