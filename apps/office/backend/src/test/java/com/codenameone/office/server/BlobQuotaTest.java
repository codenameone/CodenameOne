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

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// `office.blobs.quota` holds a document's session blobs to the configured size.
@BackendTest(properties = {"office.blobs.quota=100000"})
class BlobQuotaTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private static String body(int size) {
        return "{\"data\":\"" + Base64.getEncoder().encodeToString(new byte[size]) + "\"}";
    }

    @Test
    void anUploadUnderTheQuotaIsStoredOneOverItIsRefused() throws Exception {
        String alice = Http.account(accounts, "alice-quota");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Deck\",\"data\":\"AAEC\"}"), alice)));
        String base = "/api/documents/" + made.get("id") + "/blobs/";
        assertEquals(200, status(mvc, as(json(put(base + "clip-q.0"), body(60000)), alice)));
        // 60000 + 50000 passes the 100000 quota, far under the 2 GB default
        assertEquals(413, status(mvc, as(json(put(base + "clip-q.1"), body(50000)), alice)));
        // replacing a blob counts only the difference, so a smaller one still fits
        assertEquals(200, status(mvc, as(json(put(base + "clip-q.1"), body(40000)), alice)));
        assertEquals(200, status(mvc, as(json(put(base + "clip-q.0"), body(50000)), alice)));
    }
}
