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
import com.codenameone.office.api.StorageConnectDto;
import com.codenameone.office.api.StorageFieldValueDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import com.codenameone.office.server.quota.StorageAccount;
import com.codenameone.office.server.quota.StorageConnections;
import com.codenameone.office.server.quota.StoragePlans;
import com.codename1.backend.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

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

/// Connecting a bucket of an account's own, the guided failures, R2's keys, and
/// moving documents into the bucket and back.
@BackendTest(properties = {"office.storage.private-endpoints=true",
        "office.storage.url=file:", "office.storage.dir=target/byo-test-blobs",
        "office.storage.secret-key=byo-test-server-key", "office.storage.migrate.auto=false",
        "office.quota.free=5000"})
class StorageConnectTest {
    private static final String SECRET = "SECRET-sk-9f8e7d";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private StorageConnections connections;
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository rows;
    @Autowired
    private StoragePlans plans;

    private final ByoStore store = new ByoStore();
    private final List<String> opened = new ArrayList<String>();

    private void useFake() {
        connections.setStoreFactory((kind, endpoint, region, credential) -> {
            opened.add(endpoint + "|" + region + "|" + credential.get("accessKey") + "|" + credential.get("secretKey"));
            return store;
        });
    }

    @AfterEach
    void reset() {
        connections.setStoreFactory(null);
        documents.setRelocateRace(null);
    }

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject("root@byo.test")
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private static String minio(String bucket) {
        return "{\"provider\":\"minio\",\"fields\":[{\"name\":\"endpoint\",\"value\":\"http://fake.test:9000\"},"
                + "{\"name\":\"bucket\",\"value\":\"" + bucket + "\"},{\"name\":\"accessKey\",\"value\":\"AKID\"},"
                + "{\"name\":\"secretKey\",\"value\":\"" + SECRET + "\"}]}";
    }

    private Map connect(String user, String body) throws Exception {
        return Json.parseObject(Http.body(mvc, as(json(post("/api/storage/connect"), body), user)));
    }

    private String newDoc(String user, String text) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Doc\",\"data\":\"" + text + "\"}"), user)));
        return (String) made.get("id");
    }

    private String content(String user, String id) throws Exception {
        return (String) Json.parseObject(Http.body(mvc, as(get("/api/documents/" + id + "/content"), user)))
                .get("data");
    }

    private int inBucket(String id) throws IOException {
        int n = 0;
        for (String b : Arrays.asList("byo-a", "byo-b", "byo-c", "byo-d", "byo-e")) {
            try {
                n += store.memory.listObjects(b, "documents/" + id + "/", 100).size();
            } catch (IOException noBucket) {
                // not made in this test
            }
        }
        return n;
    }

    @Test
    void connectingProbesTheBucketAndNewContentGoesThereWithoutLeakingTheSecret() throws Exception {
        useFake();
        String ann = Http.account(accounts, "ann-byo");
        String answer = Http.body(mvc, as(json(post("/api/storage/connect"), minio("byo-a")), ann));
        Map r = Json.parseObject(answer);
        assertEquals(Boolean.TRUE, r.get("ok"), answer);
        assertEquals("fake.test:9000", ((Map) r.get("backend")).get("endpointHost"));
        assertEquals("http://fake.test:9000|us-east-1|AKID|" + SECRET, opened.get(0));
        // the probe cleaned up after itself
        assertTrue(store.memory.listObjects("byo-a", "quantum-office-probe/", 10).isEmpty());

        Map me = Json.parseObject(Http.body(mvc, as(get("/api/storage"), ann)));
        assertEquals(-1L, ((Number) me.get("quotaBytes")).longValue());
        String id = newDoc(ann, "SGVsbG8gYnVja2V0");
        assertTrue(rows.findById(id).getData().contains("\tacct:user:" + ann + "#"), rows.findById(id).getData());
        assertEquals(1, inBucket(id));
        assertEquals("SGVsbG8gYnVja2V0", content(ann, id));

        String backend = Http.body(mvc, as(get("/api/storage/backend"), ann));
        assertEquals("own", Json.parseObject(backend).get("kind"));
        String adminView = Http.body(mvc, admin(get("/api/admin/storage/accounts")));
        for (String shown : Arrays.asList(answer, backend, adminView, Http.body(mvc, as(get("/api/storage"), ann)),
                Http.body(mvc, as(get("/api/storage/migration"), ann)))) {
            assertFalse(shown.contains(SECRET), shown);
            assertFalse(shown.contains("g1:"), shown);
        }
        StorageAccount a = plans.accounts().stream().filter(x -> x.getId().equals("user:" + ann)).findFirst().get();
        assertTrue(a.getCredential().startsWith("g1:"));
        assertFalse(a.getCredential().contains(SECRET));
        assertFalse(a.toString().contains(a.getCredential()));
        String dto = new StorageConnectDto("minio", "", "", Arrays.asList(new StorageFieldValueDto("secretKey",
                SECRET))).toString();
        assertFalse(dto.contains(SECRET), dto);
    }

    private String failCode(String user, String body) throws Exception {
        Map r = connect(user, body);
        assertEquals(Boolean.FALSE, r.get("ok"));
        assertFalse(((String) r.get("hint")).isEmpty());
        return (String) r.get("code");
    }

    @Test
    void everyFailureIsAGuidedAnswer() throws Exception {
        useFake();
        String bo = Http.account(accounts, "bo-byo");
        assertEquals("missing-field", failCode(bo, "{\"provider\":\"minio\",\"fields\":[]}"));
        assertEquals("unknown-provider", failCode(bo, "{\"provider\":\"floppy\",\"fields\":[]}"));
        store.failing.put("createBucket", new IOException("S3 CREATE BUCKET s3://byo-x/ failed with 403 "
                + "InvalidAccessKeyId: The key does not exist"));
        assertEquals("bad-credentials", failCode(bo, minio("byo-x")));
        store.failing.put("createBucket", new IOException("S3 CREATE BUCKET s3://byo-x/ failed with 409 "
                + "BucketAlreadyExists: taken"));
        assertEquals("bucket-taken", failCode(bo, minio("byo-x")));
        store.failing.put("createBucket", new IOException("S3 CREATE BUCKET s3://byo-x/ failed with 400 "
                + "AuthorizationHeaderMalformed: region"));
        assertEquals("region-mismatch", failCode(bo, minio("byo-x")));
        store.failing.put("createBucket", new IOException("connect", new UnknownHostException("fake.test")));
        assertEquals("unreachable", failCode(bo, minio("byo-x")));
        store.failing.clear();
        store.failing.put("put", new IOException("S3 PUT s3://byo-x/k failed with 403 AccessDenied: no"));
        Map r = connect(bo, minio("byo-x"));
        assertEquals("missing-permission", r.get("code"));
        assertEquals("probe", r.get("step"));
        store.failing.clear();
        store.corrupt = true;
        assertEquals("probe-mismatch", failCode(bo, minio("byo-x")));
        store.corrupt = false;
        // nothing was stored by any of them
        Map me = Json.parseObject(Http.body(mvc, as(get("/api/storage"), bo)));
        assertEquals("free", me.get("plan"));
        // somebody else's account is not the caller's to connect
        String other = Http.account(accounts, "bo-other");
        assertEquals(403, status(mvc, as(json(post("/api/storage/connect"), minio("byo-x")
                .replace("{\"provider\"", "{\"ownerKind\":\"user\",\"ownerId\":\"" + other + "\",\"provider\"")),
                bo)));
    }

    private static String sha256Hex(String s) throws Exception {
        StringBuilder b = new StringBuilder();
        for (byte x : com.codename1.security.Hash.create(com.codename1.security.Hash.SHA256)
                .digest(s.getBytes("UTF-8"))) {
            b.append(Character.forDigit((x >> 4) & 0xf, 16)).append(Character.forDigit(x & 0xf, 16));
        }
        return b.toString();
    }

    @Test
    void r2KeysAreTheTokenIdAndTheHashOfTheToken() throws Exception {
        useFake();
        AtomicReference<String> seen = new AtomicReference<String>("");
        // the server runtime's own HTTP server, which runs in the native test binary as on the JVM
        HttpServer cf = HttpServer.start("127.0.0.1", 0, 16, 2, request -> { // NOPMD AvoidUsingHardCodedIP - a loopback fake
            String target = request.getTarget();
            String path = target.indexOf('?') < 0 ? target : target.substring(0, target.indexOf('?'));
            String auth = request.getHeader("Authorization");
            synchronized (seen) {
                seen.set(seen.get() + path + " ");
            }
            if (!path.startsWith("/client/v4/")) {
                return HttpServer.Response.json(404, "{}");
            }
            if (!"Bearer tok-value".equals(auth)) {
                return HttpServer.Response.json(401,
                        "{\"success\":false,\"errors\":[{\"code\":1000,\"message\":\"Invalid API Token\"}]}");
            }
            if (path.endsWith("/accounts")) {
                return HttpServer.Response.json(200,
                        "{\"success\":true,\"result\":[{\"id\":\"listedacct\",\"name\":\"Mine\"}]}");
            }
            return HttpServer.Response.json(200,
                    "{\"success\":true,\"result\":{\"id\":\"tok-id-123\",\"status\":\"active\"}}");
        });
        try {
            connections.setCloudflareApi("http://127.0.0.1:" + cf.getPort() + "/client/v4");
            String cy = Http.account(accounts, "cy-byo");
            Map r = connect(cy, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\",\"value\":\"tok-value\"},"
                    + "{\"name\":\"accountId\",\"value\":\"acct42\"},{\"name\":\"bucket\",\"value\":\"byo-c\"}]}");
            assertEquals(Boolean.TRUE, r.get("ok"), String.valueOf(r));
            assertEquals("https://acct42.r2.cloudflarestorage.com|auto|tok-id-123|" + sha256Hex("tok-value"),
                    opened.get(opened.size() - 1));
            assertTrue(seen.get().contains("/client/v4/accounts/acct42/tokens/verify"), seen.get());

            String dee = Http.account(accounts, "dee-byo");
            r = connect(dee, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\",\"value\":\"tok-value\"},"
                    + "{\"name\":\"bucket\",\"value\":\"byo-d\"}]}");
            assertEquals(Boolean.TRUE, r.get("ok"), String.valueOf(r));
            assertTrue(opened.get(opened.size() - 1).startsWith("https://listedacct.r2.cloudflarestorage.com|"));

            String eli = Http.account(accounts, "eli-byo");
            assertEquals("account-id-needed", failCode(eli, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\","
                    + "\"value\":\"nope\"}]}"));
            store.failing.put("createBucket", new IOException("S3 CREATE BUCKET failed with 403 "
                    + "InvalidAccessKeyId: unknown"));
            assertEquals("wrong-account-id", failCode(eli, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\","
                    + "\"value\":\"tok-value\"},{\"name\":\"accountId\",\"value\":\"acct42\"}]}"));
            store.failing.put("createBucket", new IOException("S3 CREATE BUCKET failed with 403 NotEntitled: "
                    + "Please enable R2 through the Cloudflare Dashboard."));
            assertEquals("r2-not-enabled", failCode(eli, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\","
                    + "\"value\":\"tok-value\"},{\"name\":\"accountId\",\"value\":\"acct42\"}]}"));
            store.failing.clear();
            assertEquals("bad-token", failCode(eli, "{\"provider\":\"r2\",\"fields\":[{\"name\":\"token\","
                    + "\"value\":\"nope\"},{\"name\":\"accountId\",\"value\":\"acct42\"}]}"));
        } finally {
            cf.stop(0);
            connections.setCloudflareApi("https://api.cloudflare.com/client/v4");
        }
    }

    @Test
    void movingInLosesNothingToASaveRacingIt() throws Exception {
        String eve = Http.account(accounts, "eve-byo");
        String id = newDoc(eve, "b2xk");
        assertFalse(rows.findById(id).getData().contains("acct:"));
        useFake();
        assertEquals(Boolean.TRUE, connect(eve, minio("byo-e")).get("ok"));
        documents.setRelocateRace(() -> {
            documents.setRelocateRace(null);
            try {
                assertEquals(200, status(mvc, as(json(put("/api/documents/" + id + "/content"),
                        "{\"title\":\"Doc\",\"data\":\"bmV3ZXI=\"}"), eve)));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        connections.runMigration("user:" + eve);
        assertEquals("bmV3ZXI=", content(eve, id));
        assertTrue(rows.findById(id).getData().contains("acct:"));
        // the save's object, and no orphan of the move's copy
        assertEquals(1, inBucket(id));
        Map m = Json.parseObject(Http.body(mvc, as(get("/api/storage/migration"), eve)));
        assertEquals("done", m.get("state"));
        assertEquals(1L, ((Number) m.get("total")).longValue());
    }

    @Test
    void aMoveResumesAfterARestartAndDisconnectingMovesBack() throws Exception {
        String fay = Http.account(accounts, "fay-byo");
        String one = newDoc(fay, "b25l");
        String two = newDoc(fay, "dHdv");
        useFake();
        assertEquals(Boolean.TRUE, connect(fay, minio("byo-b")).get("ok"));
        // half a move, then the server stopped: only one document went
        assertTrue(documents.relocate(one));
        assertEquals(1, inBucket(one));
        assertEquals(0, inBucket(two));
        assertEquals("running", Json.parseObject(Http.body(mvc, as(get("/api/storage/migration"), fay)))
                .get("state"));
        connections.resume();
        assertEquals(1, inBucket(two));
        assertEquals("dHdv", content(fay, two));
        assertEquals("done", Json.parseObject(Http.body(mvc, as(get("/api/storage/migration"), fay))).get("state"));

        Map back = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/disconnect"), "{}"), fay)));
        assertEquals(Boolean.TRUE, back.get("ok"), String.valueOf(back));
        assertEquals("running", Json.parseObject(Http.body(mvc, as(get("/api/storage/migration"), fay)))
                .get("state"));
        // until the move runs, the documents are still read from the bucket
        assertEquals("b25l", content(fay, one));
        connections.runMigration("user:" + fay);
        assertEquals(0, inBucket(one));
        assertEquals(0, inBucket(two));
        assertFalse(rows.findById(one).getData().contains("acct:"));
        assertEquals("b25l", content(fay, one));
        assertEquals("dHdv", content(fay, two));
        assertEquals("free", Json.parseObject(Http.body(mvc, as(get("/api/storage"), fay))).get("plan"));
        assertEquals("hosted", Json.parseObject(Http.body(mvc, as(get("/api/storage/backend"), fay))).get("kind"));
    }

    @Test
    void disconnectingIsRefusedWhenTheDocumentsWouldNotFit() throws Exception {
        useFake();
        String gus = Http.account(accounts, "gus-byo");
        assertEquals(Boolean.TRUE, connect(gus, minio("byo-a")).get("ok"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 6000; i++) {
            big.append('A');
        }
        String made = newDoc(gus, big.toString());
        Map used = Json.parseObject(Http.body(mvc, as(get("/api/storage"), gus)));
        assertEquals(6000L, ((Number) used.get("usedBytes")).longValue(), made + " " + used);
        Map early = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/disconnect"), "{}"), gus)));
        assertEquals("migration-running", early.get("code"));
        connections.runMigration("user:" + gus);
        assertEquals(413, status(mvc, as(json(post("/api/storage/disconnect"), "{}"), gus)));
        Map body = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/disconnect"), "{}"), gus)));
        assertEquals("quota", body.get("error"));
        // nor can an administrator revoke it, which would lose the only key to the bucket
        assertEquals(409, status(mvc, admin(json(post("/api/admin/storage/accounts/revoke"),
                "{\"ownerKind\":\"user\",\"ownerId\":\"" + gus + "\",\"quotaBytes\":0,\"plan\":\"\",\"paidUntil\":0}"))));
        assertEquals("own", Json.parseObject(Http.body(mvc, as(get("/api/storage/backend"), gus))).get("kind"));
    }

    @Test
    void joiningAGroupMovesTheChargeWithoutARecount() throws Exception {
        String hal = Http.account(accounts, "hal-byo");
        Map g = Json.parseObject(Http.body(mvc, admin(json(post("/api/groups"), "{\"name\":\"byo-team\"}"))));
        String group = (String) g.get("id");
        assertEquals(200, status(mvc, admin(json(post("/api/admin/storage/accounts"),
                "{\"ownerKind\":\"group\",\"ownerId\":\"" + group + "\",\"quotaBytes\":100000,\"plan\":\"Team\","
                        + "\"paidUntil\":0}"))));
        newDoc(hal, "AAAAAAAAAA");
        assertEquals(200, status(mvc, admin(json(put("/api/groups/" + group + "/members"),
                "{\"username\":\"" + hal + "\",\"role\":\"member\"}"))));
        Map me = Json.parseObject(Http.body(mvc, as(get("/api/storage"), hal)));
        assertEquals("group:" + group, me.get("accountId"));
        assertEquals(10L, ((Number) me.get("usedBytes")).longValue());
    }

    private String blobOf(String user, String path) throws Exception {
        return (String) Json.parseObject(Http.body(mvc, as(get(path), user))).get("data");
    }

    private int blobsIn(String bucket, String id) throws IOException {
        try {
            return store.memory.listObjects(bucket, "session-blobs/" + id + "/", 100).size();
        } catch (IOException noBucket) {
            return 0;
        }
    }

    private static int hostedBlobs(String id) {
        String[] names = new File("target/byo-test-blobs/office/session-blobs/" + id).list();
        return names == null ? 0 : names.length;
    }

    @Test
    void sessionBlobsMoveWithTheirDocumentAndBack() throws Exception {
        String ivy = Http.account(accounts, "ivy-byo");
        String id = newDoc(ivy, "aXZ5");
        String base = "/api/documents/" + id + "/blobs/";
        assertEquals(200, status(mvc, as(json(put(base + "clip.0"), "{\"data\":\"QUJD\"}"), ivy)));
        assertEquals(3L, plans.blobBytes(id));
        assertEquals(2, hostedBlobs(id));
        useFake();
        assertEquals(Boolean.TRUE, connect(ivy, minio("byo-g")).get("ok"));
        // before the move a new blob goes where the account writes now, and both are found
        assertEquals(200, status(mvc, as(json(put(base + "clip.1"), "{\"data\":\"REVG\"}"), ivy)));
        assertEquals(6L, plans.blobBytes(id));
        assertEquals("QUJD", blobOf(ivy, base + "clip.0"));
        assertEquals("REVG", blobOf(ivy, base + "clip.1"));
        List<String> mid = new ArrayList<String>();
        documents.setRelocateRace(() -> {
            documents.setRelocateRace(null);
            try {
                mid.add(blobOf(ivy, base + "clip.0"));
                mid.add(blobOf(ivy, base + "clip.1"));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        connections.runMigration("user:" + ivy);
        assertEquals(Arrays.asList("QUJD", "REVG"), mid);
        // both blobs and the usage counter are in the bucket, none left on the server
        assertEquals(3, blobsIn("byo-g", id));
        assertEquals(0, hostedBlobs(id));
        assertEquals("QUJD", blobOf(ivy, base + "clip.0"));
        assertEquals(6L, plans.blobBytes(id));
        documents.recountStorage();
        assertEquals(6L, plans.blobBytes(id));

        Map back = Json.parseObject(Http.body(mvc, as(json(post("/api/storage/disconnect"), "{}"), ivy)));
        assertEquals(Boolean.TRUE, back.get("ok"), String.valueOf(back));
        // the disconnect recounted while the blobs were still in the bucket
        assertEquals(6L, plans.blobBytes(id));
        assertEquals("REVG", blobOf(ivy, base + "clip.1"));
        connections.runMigration("user:" + ivy);
        assertEquals(0, blobsIn("byo-g", id));
        assertEquals(3, hostedBlobs(id));
        assertEquals("QUJD", blobOf(ivy, base + "clip.0"));
        assertEquals("REVG", blobOf(ivy, base + "clip.1"));
        assertEquals(6L, plans.blobBytes(id));
    }

    @Test
    void disconnectingAGroupChecksWhereItsMembersFallBack() throws Exception {
        useFake();
        String jo = Http.account(accounts, "jo-byo");
        Map g = Json.parseObject(Http.body(mvc, admin(json(post("/api/groups"), "{\"name\":\"byo-own\"}"))));
        String group = (String) g.get("id");
        String owner = "\"ownerKind\":\"group\",\"ownerId\":\"" + group + "\"";
        Map made = Json.parseObject(Http.body(mvc, admin(json(post("/api/storage/connect"),
                minio("byo-h").replace("{\"provider\":\"minio\",", "{\"provider\":\"minio\"," + owner + ",")))));
        assertEquals(Boolean.TRUE, made.get("ok"), String.valueOf(made));
        assertEquals(200, status(mvc, admin(json(put("/api/groups/" + group + "/members"),
                "{\"username\":\"" + jo + "\",\"role\":\"member\"}"))));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 6000; i++) {
            big.append('A');
        }
        newDoc(jo, big.toString());
        connections.runMigration("group:" + group);
        // jo falls back to the free tier, 5000 bytes, and holds 6000
        assertEquals(413, status(mvc, admin(json(post("/api/storage/disconnect"), "{" + owner + "}"))));
        Map body = Json.parseObject(Http.body(mvc, admin(json(post("/api/storage/disconnect"), "{" + owner + "}"))));
        assertEquals("quota", body.get("error"));
        assertEquals("free:" + jo, body.get("accountId"));
        assertEquals("own", Json.parseObject(Http.body(mvc, as(get("/api/storage/backend"), jo))).get("kind"));
        plans.setFreeQuota("root@byo.test", 100000L);
        try {
            Map back = Json.parseObject(Http.body(mvc, admin(json(post("/api/storage/disconnect"), "{" + owner + "}"))));
            assertEquals(Boolean.TRUE, back.get("ok"), String.valueOf(back));
        } finally {
            plans.setFreeQuota("root@byo.test", 5000L);
        }
    }
}
