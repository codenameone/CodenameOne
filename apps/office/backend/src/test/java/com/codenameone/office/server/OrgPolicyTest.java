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
import com.codenameone.office.server.policy.Policies;
import org.junit.jupiter.api.Test;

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

@BackendTest
class OrgPolicyTest {
    private static final String ADMIN = "root-policy@office.test";
    private static final String OPEN = policy("open", "", "allowed", "local", false);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private static MockRequestBuilder admin(MockRequestBuilder request) {
        return request.with(jwt().subject(ADMIN)
                .authorities("ROLE_" + Accounts.ROLE, "ROLE_" + Accounts.ADMIN));
    }

    private static String policy(String sharing, String domains, String macros, String ai, boolean hold) {
        return "{\"orgName\":\"Acme\",\"logoUrl\":\"https://acme.test/logo.png\",\"logoData\":\"\","
                + "\"primaryColor\":\"#123abc\",\"accentColor\":\"\",\"fontFamily\":\"Inter\","
                + "\"sharing\":\"" + sharing + "\",\"allowedDomains\":\"" + domains + "\","
                + "\"publicLinks\":false,\"macros\":\"" + macros + "\",\"ai\":\"" + ai + "\","
                + "\"aiEndpoint\":\"\",\"endToEndDefault\":true,\"retentionDays\":30,"
                + "\"legalHold\":" + hold + ",\"residency\":\"eu\"}";
    }

    @Test
    void onlyAnAdminSetsThePolicyAndEveryoneReadsIt() throws Exception {
        String bob = Http.account(accounts, "bob-policy");
        assertEquals(403, status(mvc, as(json(put("/api/policy"), OPEN), bob)));
        assertEquals(403, status(mvc, as(get("/api/audit"), bob)));
        assertEquals(400, status(mvc, admin(json(put("/api/policy"),
                policy("everyone", "", "allowed", "local", false)))));
        assertEquals(400, status(mvc, admin(json(put("/api/policy"),
                policy("open", "", "allowed", "org", false)))));
        assertEquals(200, status(mvc, admin(json(put("/api/policy"),
                policy("open", "", "disabled", "none", false)))));
        Map read = Json.parseObject(Http.body(mvc, as(get("/api/policy"), bob)));
        assertEquals("Acme", read.get("orgName"));
        assertEquals("disabled", read.get("macros"));
        assertEquals("none", read.get("ai"));
        assertEquals("#123abc", read.get("primaryColor"));
        assertEquals(Boolean.TRUE, read.get("endToEndDefault"));
        assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN))));
    }

    @Test
    void sharingLegalHoldAndTheAuditLogAreEnforcedOnTheServer() throws Exception {
        String alice = Http.account(accounts, "alice-policy");
        String bob = Http.account(accounts, "bob-policy2");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Held\",\"data\":\"AAEC\"}"), alice)));
        String base = "/api/documents/" + made.get("id");
        try {
            assertEquals(200, status(mvc, admin(json(put("/api/policy"),
                    policy("domains", "partner.test, other.test", "allowed", "local", true)))));
            String r = status(mvc, as(json(put(base + "/shares"),
                    "{\"username\":\"" + bob + "\",\"role\":\"reader\"}"), alice)) + "";
            assertEquals("403", r);
            assertEquals(403, status(mvc, as(delete(base), alice)));

            assertEquals(200, status(mvc, admin(json(put("/api/policy"),
                    policy("domains", "Office.Test", "allowed", "local", false)))));
            assertEquals(200, status(mvc, as(json(put(base + "/shares"),
                    "{\"username\":\"" + bob + "\",\"role\":\"reader\"}"), alice)));
            assertEquals(200, status(mvc, as(delete(base), alice)));

            List log = (List) Json.parse(Http.body(mvc, admin(get("/api/audit"))));
            boolean shared = false;
            boolean deleted = false;
            boolean changed = false;
            for (Object o : log) {
                Map e = (Map) o;
                shared |= Policies.SHARED.equals(e.get("action")) && alice.equals(e.get("actor"));
                deleted |= Policies.TRASHED.equals(e.get("action")) && "Held".equals(e.get("detail"));
                changed |= Policies.POLICY_CHANGED.equals(e.get("action")) && ADMIN.equals(e.get("actor"));
            }
            assertTrue(shared, log.toString());
            assertTrue(deleted, log.toString());
            assertTrue(changed, log.toString());
        } finally {
            assertEquals(200, status(mvc, admin(json(put("/api/policy"), OPEN))));
        }
    }

    @Test
    void domainsCompareWholeAndWithoutCase() {
        assertTrue(Policies.domainAllowed("a@Acme.Test", "x.test,acme.test"));
        assertFalse(Policies.domainAllowed("a@evilacme.test", "acme.test"));
        assertFalse(Policies.domainAllowed("nobody", "acme.test"));
        assertFalse(Policies.domainAllowed("a@acme.test", ""));
    }
}
