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
import com.codenameone.office.server.quota.StorageConnections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Connecting a bucket made the server open a connection to whatever endpoint was typed, and
/// splice the typed region into a provider's host, then echo what answered. A user could
/// point it at the cloud's metadata service or a neighbour on the server's network. Without
/// `office.storage.private-endpoints` such an address, and a region that is not one, are
/// refused before anything is opened.
@BackendTest(properties = {"office.storage.url=file:", "office.storage.dir=target/private-endpoint-blobs",
        "office.storage.secret-key=private-endpoint-key"})
class StoragePrivateEndpointTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private StorageConnections connections;

    private final List<String> opened = new ArrayList<String>();

    @AfterEach
    void reset() {
        connections.setStoreFactory(null);
    }

    private String code(String user, String provider, String field, String value) throws Exception {
        String body = "{\"provider\":\"" + provider + "\",\"fields\":[{\"name\":\"" + field + "\",\"value\":\""
                + value + "\"},{\"name\":\"bucket\",\"value\":\"byo-p\"},{\"name\":\"accessKey\",\"value\":\"AKID\"},"
                + "{\"name\":\"secretKey\",\"value\":\"sk\"}]}";
        Map r = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/connect"), body), user)));
        return (String) r.get("code");
    }

    @Test
    void anEndpointOnAPrivateNetworkOrASplicedRegionIsRefused() throws Exception {
        connections.setStoreFactory((kind, endpoint, region, credential) -> {
            opened.add(endpoint);
            throw new java.io.IOException("not reached");
        });
        String ivy = Http.account(accounts, "ivy-private");
        String[] internal = {"http://127.0.0.1:9000", "http://localhost:9000", "http://169.254.169.254/latest",
            "http://10.1.2.3", "http://[::1]:9000", "http://2130706433/", "http://192.168.0.10:9000",
            "https://user@example.com"};
        for (String e : internal) {
            String got = code(ivy, "minio", "endpoint", e);
            assertTrue("private-endpoint".equals(got) || "bad-endpoint".equals(got), e + " answered " + got);
        }
        assertEquals("bad-endpoint", code(ivy, "minio", "endpoint", "file:///etc/passwd"));
        // a region is spliced into the provider's host name
        assertEquals("bad-region", code(ivy, "wasabi", "region", "169.254.169.254#"));
        assertEquals("bad-region", code(ivy, "aws", "region", "x.evil.example/"));
        // a Google key file names the address its token is fetched from, and the server posts to it
        String key = "{\\\"type\\\":\\\"service_account\\\",\\\"token_uri\\\":\\\"http://10.0.0.5:8080/admin\\\"}";
        String got = code(ivy, "gcs", "serviceAccountJson", key);
        assertTrue("private-endpoint".equals(got) || "bad-endpoint".equals(got), "token_uri answered " + got);
        assertEquals("[]", opened.toString(), "nothing was opened");
    }
}
