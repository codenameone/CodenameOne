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
import com.codenameone.office.server.workflow.SubmitTarget;
import com.codenameone.office.server.workflow.SubmitTargetRepository;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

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

/// Submissions are recorded whatever their target, and read back only by the submitter, a lead
/// of the submitter's group while staffViewSubmissions allows, or an administrator.
@BackendTest
class SubmissionRecordsTest {
    private static final String ADMIN = "root-records@office.test";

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

    private String group(String name) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, admin(json(post("/api/groups"), "{\"name\":\"" + name
                + "\",\"kind\":\"class\",\"parentId\":\"\",\"policyPreset\":\"\"}"))));
        return (String) made.get("id");
    }

    private void assign(String group, String user, String role) throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/groups/" + group + "/members"),
                "{\"username\":\"" + user + "\",\"role\":\"" + role + "\"}"))));
    }

    private void staffMayView(boolean on) throws Exception {
        assertEquals(200, status(mvc, admin(json(put("/api/privacy"), "{\"preset\":\"custom\","
                + "\"studentGroup\":\"students\",\"studentPublicLinks\":true,\"studentAi\":\"server\","
                + "\"staffAi\":\"cloud\",\"studentExport\":true,\"studentPrint\":true,\"watermark\":false,"
                + "\"dlp\":\"off\",\"minimalProfile\":false,\"classOnlyNearby\":false,"
                + "\"staffViewSubmissions\":" + on + ",\"student\":false}"))));
    }

    private void submit(String target, String user, String title) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"" + title + "\",\"data\":\"" + Base64.getEncoder().encodeToString(
                        "plain words".getBytes(StandardCharsets.ISO_8859_1)) + "\"}"), user)));
        String body = "{\"targetId\":\"" + target + "\",\"documentId\":\"" + made.get("id")
                + "\",\"fileName\":\"" + title + ".txt\",\"contentType\":\"text/plain\",\"data\":\""
                + Base64.getEncoder().encodeToString("hello".getBytes(StandardCharsets.ISO_8859_1)) + "\"}";
        try {
            status(mvc, as(json(post("/api/submit"), body), user));
        } catch (Exception unreachable) {
            // the target is unreachable on purpose: the record is what is tested
        }
    }

    @Test
    void leadsSeeTheirGroupsOnlyAndOnlyWhileTheSwitchAllows() throws Exception {
        staffMayView(true);
        SubmitTarget t = new SubmitTarget();
        String target = Ids.next();
        t.setId(target);
        t.setKind("webhook");
        t.setName("Nowhere");
        t.setUrl("http://127.0.0.1:9/x");
        targets.insert(t);
        String alice = Http.account(accounts, "alice-records");
        String bob = Http.account(accounts, "bob-records");
        String lead1 = Http.account(accounts, "lead1-records");
        String lead2 = Http.account(accounts, "lead2-records");
        String a = group("Records A");
        String b = group("Records B");
        assign(a, alice, "member");
        assign(a, lead1, "lead");
        assign(b, bob, "member");
        assign(b, lead2, "lead");
        submit(target, alice, "AliceEssay");
        submit(target, bob, "BobEssay");

        String mine = Http.body(mvc, as(get("/api/submissions"), alice));
        assertTrue(mine.contains("AliceEssay.txt") && mine.contains("Records A"), mine);
        assertTrue(mine.contains("\"status\":\"failed\""), "delivery failed and says so: " + mine);
        assertTrue(mine.contains("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"), mine);
        assertFalse(mine.contains("BobEssay"), "a student sees only their own: " + mine);

        String led = Http.body(mvc, as(get("/api/submissions"), lead1));
        assertTrue(led.contains("AliceEssay.txt"), led);
        assertFalse(led.contains("BobEssay"), "another group's submissions stay hidden: " + led);
        assertEquals(200, status(mvc, as(get("/api/submissions/groups/" + a), lead1)));
        assertEquals(403, status(mvc, as(get("/api/submissions/groups/" + b), lead1)), "other group's lead");
        assertEquals(403, status(mvc, as(get("/api/submissions/groups/" + a), lead2)), "other group's lead");
        assertEquals(403, status(mvc, as(get("/api/submissions/groups/" + a), alice)), "a member is no lead");
        assertEquals(200, status(mvc, admin(get("/api/submissions/groups/" + b))));

        staffMayView(false);
        assertEquals(403, status(mvc, as(get("/api/submissions/groups/" + a), lead1)), "the switch is off");
        assertFalse(Http.body(mvc, as(get("/api/submissions"), lead1)).contains("AliceEssay"));
        assertTrue(Http.body(mvc, as(get("/api/submissions"), alice)).contains("AliceEssay"),
                "a submitter's own record does not depend on the switch");

        String audit = Http.body(mvc, admin(get("/api/audit?action=submissions-denied")));
        assertTrue(audit.contains("submissions-denied"), audit);
    }
}
