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
import com.codenameone.office.server.documents.DocumentLink;
import com.codenameone.office.server.documents.DocumentLinkRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.delete;
import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Public links: a token opens one document with one role, without signing in, and
/// nothing else does.
@BackendTest
class ShareLinksTest {
    private static final String ADMIN = "root-links@office.test";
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
    private DocumentLinkRepository links;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private String create(String owner) throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN_POLICY))));
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Linked\",\"data\":\"AAEC\"}"), owner)));
        return (String) made.get("id");
    }

    private Map link(String owner, String id, String body) throws Exception {
        return Json.parseObject(Http.body(mvc, as(json(post("/api/documents/" + id + "/links"), body), owner)));
    }

    @Test
    void aReaderLinkOpensTheDocumentAndNothingElse() throws Exception {
        String alice = Http.account(accounts, "alice-links");
        String id = create(alice);
        // no bearer and no link: nothing
        assertEquals(401, status(mvc, get("/api/documents/" + id + "/content")));
        assertEquals(401, status(mvc, get("/link/")));
        // the old "anyone" share is not a thing any more
        assertEquals(404, status(mvc, as(json(put("/api/documents/" + id + "/shares"),
                "{\"username\":\"anyone\",\"role\":\"reader\"}"), alice)));

        Map made = link(alice, id, "{\"role\":\"\",\"expiresInSeconds\":0}");
        String token = (String) made.get("token");
        assertEquals("reader", made.get("role"));
        assertEquals("/link/" + token, made.get("path"));
        assertEquals(43, token.length(), token);
        assertFalse(token.equals(made.get("id")), "the id is the hash, never the token");

        assertEquals(200, status(mvc, get("/link/" + token)));
        assertTrue(Http.body(mvc, get("/link/" + token)).indexOf("AAEC") > 0);
        assertEquals(401, status(mvc, get("/link/" + token.substring(1) + "A")));
        assertEquals(401, status(mvc, get("/link/" + made.get("id"))));
        // a reader's link does not write, and opens nothing below it
        assertEquals(403, status(mvc, json(put("/link/" + token), "{\"data\":\"AQID\"}")));
        assertTrue(Http.body(mvc, as(get("/api/documents/" + id + "/content"), alice)).indexOf("AAEC") > 0);
        // nothing is routed below a token, and no chain lets anything through there
        assertEquals(404, status(mvc, get("/link/" + token + "/content")));

        // the listing never repeats the token
        List listed = (List) Json.parse(Http.body(mvc, as(get("/api/documents/" + id + "/links"), alice)));
        assertEquals(1, listed.size());
        assertEquals("", ((Map) listed.get(0)).get("token"));

        assertEquals(200, status(mvc, as(delete("/api/documents/" + id + "/links/" + made.get("id")), alice)));
        assertEquals(401, status(mvc, get("/link/" + token)));
    }

    @Test
    void sealingADocumentEndsTheLinksMadeWhileItWasReadable() throws Exception {
        String alice = Http.account(accounts, "alice-links-seal");
        String id = create(alice);
        String token = (String) link(alice, id, "{\"role\":\"editor\",\"expiresInSeconds\":0}").get("token");
        assertEquals(200, status(mvc, get("/link/" + token)));
        assertEquals(200, status(mvc, as(json(put("/api/documents/" + id + "/mode"),
                "{\"title\":\"c2VhbGVk\",\"data\":\"RTEJc2VhbGVk\",\"endToEnd\":true}"), alice)));
        // the old editor link neither reads the sealed bytes nor writes over them
        assertEquals(401, status(mvc, get("/link/" + token)));
        assertEquals(401, status(mvc, json(put("/link/" + token), "{\"title\":\"x\",\"data\":\"AQID\"}")));
        assertTrue(Http.body(mvc, as(get("/api/documents/" + id + "/content"), alice)).indexOf("c2VhbGVk") > 0);
    }

    @Test
    void anEditorLinkWritesAndAnExpiredOneOpensNothing() throws Exception {
        String alice = Http.account(accounts, "alice-links-edit");
        String id = create(alice);
        Map made = link(alice, id, "{\"role\":\"editor\",\"expiresInSeconds\":3600}");
        String token = (String) made.get("token");
        assertTrue(((Number) made.get("expiresAt")).longValue() > System.currentTimeMillis());
        assertEquals(200, status(mvc, json(put("/link/" + token), "{\"title\":\"Linked\",\"data\":\"AQID\"}")));
        assertTrue(Http.body(mvc, as(get("/api/documents/" + id + "/content"), alice)).indexOf("AQID") > 0);

        DocumentLink row = links.findById((String) made.get("id"));
        row.setExpiresAt(Instant.now().minusSeconds(1));
        links.save(row);
        assertEquals(401, status(mvc, get("/link/" + token)));
        assertEquals(401, status(mvc, json(put("/link/" + token), "{\"data\":\"AAEC\"}")));
    }

    @Test
    void onlyTheOwnerMakesListsAndRevokesLinks() throws Exception {
        String alice = Http.account(accounts, "alice-links-owner");
        String bob = Http.account(accounts, "bob-links-owner");
        String carol = Http.account(accounts, "carol-links-owner");
        String id = create(alice);
        String base = "/api/documents/" + id;
        assertEquals(200, status(mvc, as(json(put(base + "/shares"),
                "{\"username\":\"" + bob + "\",\"role\":\"editor\"}"), alice)));
        Map made = link(alice, id, "{\"role\":\"reader\",\"expiresInSeconds\":0}");

        assertEquals(403, status(mvc, as(json(post(base + "/links"), "{\"role\":\"reader\"}"), bob)));
        assertEquals(404, status(mvc, as(json(post(base + "/links"), "{\"role\":\"reader\"}"), carol)));
        assertEquals(403, status(mvc, as(get(base + "/links"), bob)));
        assertEquals(403, status(mvc, as(delete(base + "/links/" + made.get("id")), bob)));
        assertEquals(404, status(mvc, as(delete(base + "/links/" + made.get("id")), carol)));
        assertEquals(401, status(mvc, json(post(base + "/links"), "{\"role\":\"reader\"}")));
        assertEquals(400, status(mvc, as(json(post(base + "/links"), "{\"role\":\"owner\"}"), alice)));
        assertEquals(200, status(mvc, get("/link/" + made.get("token"))));
    }
}
