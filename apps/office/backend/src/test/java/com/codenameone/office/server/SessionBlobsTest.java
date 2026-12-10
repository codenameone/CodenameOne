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

import java.util.Base64;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// The blob store of a document's live session: the clips a shared deck sends as pieces,
/// with the same access rules as the document's content.
@BackendTest
class SessionBlobsTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    @Test
    void editorsPutEveryoneSharedReadsStrangersSeeNothing() throws Exception {
        String alice = Http.account(accounts, "alice-blobs");
        String bob = Http.account(accounts, "bob-blobs");
        String carol = Http.account(accounts, "carol-blobs");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Deck\",\"data\":\"AAEC\"}"), alice)));
        String base = "/api/documents/" + made.get("id") + "/blobs/";
        assertEquals(200, status(mvc, as(json(put("/api/documents/" + made.get("id") + "/shares"),
                "{\"username\":\"" + bob + "\",\"role\":\"reader\"}"), alice)));

        byte[] piece = new byte[70000];
        for (int i = 0; i < piece.length; i++) {
            piece[i] = (byte) (i * 7);
        }
        String body = "{\"data\":\"" + Base64.getEncoder().encodeToString(piece) + "\"}";
        assertEquals(200, status(mvc, as(json(put(base + "clip-abc.0"), body), alice)));
        Map got = Json.parseObject(Http.body(mvc, as(get(base + "clip-abc.0"), bob)));
        assertArrayEquals(piece, Base64.getDecoder().decode((String) got.get("data")));
        // a reader reads but does not write; a stranger cannot tell the document exists
        assertEquals(403, status(mvc, as(json(put(base + "clip-abc.1"), body), bob)));
        assertEquals(404, status(mvc, as(get(base + "clip-abc.0"), carol)));
        assertEquals(404, status(mvc, as(json(put(base + "clip-abc.0"), body), carol)));
        assertEquals(401, status(mvc, get(base + "clip-abc.0")));
        // a blob that was never put, a name that would climb out, one past the size cap
        assertEquals(404, status(mvc, as(get(base + "clip-none.m"), alice)));
        assertEquals(400, status(mvc, as(json(put(base + "..usage"), body), alice)));
        assertEquals(400, status(mvc, as(json(put(base + "a%2Fb"), body), alice)));
        String big = "{\"data\":\"" + Base64.getEncoder().encodeToString(new byte[8 * 1024 * 1024 + 1]) + "\"}";
        assertEquals(413, status(mvc, as(json(put(base + "clip-big.0"), big), alice)));
    }
}
