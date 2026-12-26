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
import com.codename1.backend.aws.Credentials;
import com.codename1.backend.aws.S3;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import com.codenameone.office.server.quota.StorageConnections;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// A bucket of an account's own on a real S3-compatible server: MinIO. Skipped
/// unless `-Doffice.minio.url=http://127.0.0.1:<port>` or `OFFICE_MINIO_URL` (with `office.minio.user`
/// and `office.minio.password`, MinIO's root credentials) names one, for example
/// `podman run -d --name minio-office-byo -p 127.0.0.1::9000 -e MINIO_ROOT_USER=...
/// -e MINIO_ROOT_PASSWORD=... cgr.dev/chainguard/minio server /data`.
@BackendTest(properties = {"office.storage.private-endpoints=true",
        "office.storage.url=file:", "office.storage.dir=target/minio-test-blobs",
        "office.storage.secret-key=minio-test-server-key", "office.storage.migrate.auto=false"})
class StorageMinioTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private StorageConnections connections;
    @Autowired
    private OfficeDocumentRepository rows;

    private String newDoc(String user, String text) throws Exception {
        return (String) Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Doc\",\"data\":\"" + text + "\"}"), user))).get("id");
    }

    private String content(String user, String id) throws Exception {
        return (String) Json.parseObject(Http.body(mvc, as(get("/api/documents/" + id + "/content"), user)))
                .get("data");
    }

    @Test
    void documentsLiveInTheConnectedMinioBucket() throws Exception {
        String url = setting("office.minio.url", "OFFICE_MINIO_URL", "");
        assumeTrue(!url.isEmpty(), "set -Doffice.minio.url to run against MinIO");
        String user = setting("office.minio.user", "OFFICE_MINIO_USER", "minioadmin");
        String password = setting("office.minio.password", "OFFICE_MINIO_PASSWORD", "minioadmin");
        String bucket = "quantum-office-it-" + Long.toHexString(System.currentTimeMillis());

        String kim = Http.account(accounts, "kim-minio");
        String before = newDoc(kim, "YmVmb3Jl");
        String blobs = "/api/documents/" + before + "/blobs/";
        assertEquals(200, status(mvc, as(json(put(blobs + "clip.0"), "{\"data\":\"QUJD\"}"), kim)));
        String answer = Http.body(mvc, as(json(post("/api/storage/connect"), "{\"provider\":\"minio\",\"fields\":["
                + "{\"name\":\"endpoint\",\"value\":\"" + url + "\"},{\"name\":\"bucket\",\"value\":\"" + bucket
                + "\"},{\"name\":\"accessKey\",\"value\":\"" + user + "\"},{\"name\":\"secretKey\",\"value\":\""
                + password + "\"}]}"), kim));
        assertEquals(Boolean.TRUE, Json.parseObject(answer).get("ok"), answer);
        assertTrue(!answer.contains(password));

        String after = newDoc(kim, "YWZ0ZXI=");
        assertTrue(rows.findById(after).getData().contains("\tacct:"));
        assertEquals("YWZ0ZXI=", content(kim, after));

        connections.runMigration("user:" + kim);
        Map m = Json.parseObject(Http.body(mvc, as(get("/api/storage/migration"), kim)));
        assertEquals("done", m.get("state"), String.valueOf(m));
        assertTrue(rows.findById(before).getData().contains("\tacct:"));
        assertEquals("YmVmb3Jl", content(kim, before));

        S3 direct = S3.forEndpoint(new Credentials(user, password, null), "us-east-1", url);
        assertEquals(1, direct.listObjects(bucket, "documents/" + before + "/", 10).size());
        assertEquals(1, direct.listObjects(bucket, "documents/" + after + "/", 10).size());
        // the session blob and its usage counter moved with the document
        assertEquals(2, direct.listObjects(bucket, "session-blobs/" + before + "/", 10).size());
        assertEquals("QUJD", Json.parseObject(Http.body(mvc, as(get(blobs + "clip.0"), kim))).get("data"));
    }

    // a system property on the JVM; the compiled run's binary sees only the environment
    private static String setting(String property, String variable, String fallback) {
        String v = System.getProperty(property);
        if (v == null || v.isEmpty()) {
            v = System.getenv(variable);
        }
        return v == null || v.isEmpty() ? fallback : v;
    }
}
