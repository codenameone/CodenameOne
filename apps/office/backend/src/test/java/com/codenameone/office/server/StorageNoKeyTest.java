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

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Without `office.storage.secret-key` no bucket can be connected, and the person
/// is told an administrator must set it; the catalog still lists every vendor.
@BackendTest
class StorageNoKeyTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    @Test
    void connectingWithoutAServerKeyIsRefusedWithGuidance() throws Exception {
        String ida = Http.account(accounts, "ida-nokey");
        Map r = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/connect"), "{\"provider\":\"r2\","
                + "\"fields\":[{\"name\":\"token\",\"value\":\"t\"}]}"), ida)));
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertEquals("no-server-key", r.get("code"));
        assertTrue(((String) r.get("hint")).contains("office.storage.secret-key"));
        String providers = Http.body(mvc, as(get("/api/storage/providers"), ida));
        assertTrue(providers.contains("\"id\":\"r2\""), providers);
        assertTrue(providers.contains("workers_r2"), providers);
        assertFalse(providers.contains("\"id\":\"floppy\""));
    }
}
