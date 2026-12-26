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

import com.codename1.backend.Crypto;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.delete;
import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// The storage quota over HTTP: the guided 413, the caller's storage, and the
/// signed billing hook.
@BackendTest(properties = {"office.quota.free=1000", "office.billing.secret=billing-test-secret"})
class StorageQuotaTest {
    private static final String SECRET = "billing-test-secret";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private static String doc(int size) {
        StringBuilder b = new StringBuilder("{\"title\":\"Doc\",\"data\":\"");
        for (int i = 0; i < size; i++) {
            b.append('A');
        }
        return b.append("\"}").toString();
    }

    private static String sign(String body) throws Exception {
        // the runtime's HMAC, so this compiles in the native test binary; held to a known
        // answer by signingMatchesAKnownAnswer
        StringBuilder hex = new StringBuilder("sha256=");
        for (byte b : Crypto.hmac(Crypto.SHA256, SECRET.getBytes("UTF-8"), body.getBytes("UTF-8"))) {
            hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        }
        return hex.toString();
    }

    private Map mine(String user) throws Exception {
        return Json.parseObject(Http.body(mvc, as(get("/api/storage"), user)));
    }

    @Test
    void signingMatchesAKnownAnswer() throws Exception {
        // computed outside Java: python3 hmac.new(b"billing-test-secret", body, sha256)
        assertEquals("sha256=66f5571112a713a3a6e154739b695104a03e8fe8eeb64814b37ff91768a97975", sign("{\"known\":\"answer\"}"));
    }

    @Test
    void aWriteOverTheQuotaAnswersAGuided413AndDeletingStillWorks() throws Exception {
        String ann = Http.account(accounts, "ann-quota");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"), doc(600)), ann)));
        assertEquals(413, status(mvc, as(json(post("/api/documents"), doc(600)), ann)));
        Map body = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"), doc(600)), ann)));
        assertEquals("quota", body.get("error"));
        assertEquals("user", body.get("accountKind"));
        assertEquals("free", body.get("plan"));
        assertEquals(600L, ((Number) body.get("usedBytes")).longValue());
        assertEquals(1000L, ((Number) body.get("quotaBytes")).longValue());
        assertEquals(Boolean.TRUE, body.get("canUpgrade"));

        Map me = mine(ann);
        assertEquals(600L, ((Number) me.get("usedBytes")).longValue());
        assertEquals(1000L, ((Number) me.get("quotaBytes")).longValue());
        assertEquals("free:" + ann, me.get("accountId"));

        assertEquals(200, status(mvc, as(delete("/api/documents/" + made.get("id")), ann)));
        assertEquals(0L, ((Number) mine(ann).get("usedBytes")).longValue());
        assertEquals(200, status(mvc, as(json(post("/api/documents"), doc(600)), ann)));
    }

    @Test
    void theBillingHookSetsAPlanOnlyWithAGoodSignature() throws Exception {
        String bea = Http.account(accounts, "bea-billing");
        String body = "{\"ownerKind\":\"user\",\"ownerId\":\"" + bea + "\",\"plan\":\"Pro\",\"quotaBytes\":50000,"
                + "\"paidUntil\":0,\"issuedAt\":" + System.currentTimeMillis() + "}";
        assertEquals(401, status(mvc, json(post("/api/billing/plan"), body)
                .header("X-Office-Signature", "sha256=00")));
        assertEquals(401, status(mvc, json(post("/api/billing/plan"), body)
                .header("X-Office-Signature", sign(body.replace("50000", "90000")))));
        assertEquals("free", mine(bea).get("plan"));
        String stale = body.replace("\"issuedAt\":", "\"issuedAt\":1");
        assertEquals(401, status(mvc, json(post("/api/billing/plan"), stale)
                .header("X-Office-Signature", sign(stale))));

        assertEquals(200, status(mvc, json(post("/api/billing/plan"), body)
                .header("X-Office-Signature", sign(body))));
        Map me = mine(bea);
        assertEquals("Pro", me.get("plan"));
        assertEquals(50000L, ((Number) me.get("quotaBytes")).longValue());
        assertEquals("user:" + bea, me.get("accountId"));
        assertEquals(200, status(mvc, as(json(post("/api/documents"), doc(2000)), bea)));
    }

    // The hook took any signed request inside its five-minute window, in any order: an upgrade
    // captured and sent again after a later downgrade put the paid plan back. A change older
    // than the last one applied for that owner is refused and changes nothing.
    @Test
    void aReplayedPlanChangeCannotUndoANewerOne() throws Exception {
        String cy = Http.account(accounts, "cy-billing");
        long now = System.currentTimeMillis();
        String up = "{\"ownerKind\":\"user\",\"ownerId\":\"" + cy + "\",\"plan\":\"Pro\",\"quotaBytes\":50000,"
                + "\"paidUntil\":0,\"issuedAt\":" + (now - 2000) + "}";
        String down = "{\"ownerKind\":\"user\",\"ownerId\":\"" + cy + "\",\"plan\":\"Basic\",\"quotaBytes\":2000,"
                + "\"paidUntil\":0,\"issuedAt\":" + (now - 1000) + "}";
        assertEquals(200, status(mvc, json(post("/api/billing/plan"), up).header("X-Office-Signature", sign(up))));
        assertEquals(200, status(mvc, json(post("/api/billing/plan"), down).header("X-Office-Signature", sign(down))));
        // the billing system retrying the request it got no answer to is told it worked
        assertEquals(200, status(mvc, json(post("/api/billing/plan"), down).header("X-Office-Signature", sign(down))));
        assertEquals(409, status(mvc, json(post("/api/billing/plan"), up).header("X-Office-Signature", sign(up))),
                "the captured upgrade is older than the downgrade");
        assertEquals("Basic", mine(cy).get("plan"));
        assertEquals(2000L, ((Number) mine(cy).get("quotaBytes")).longValue());
    }
}
