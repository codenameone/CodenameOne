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

import com.codename1.backend.HttpServer;
import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.api.DecisionDto;
import com.codenameone.office.api.StartWorkflowDto;
import com.codenameone.office.api.WorkflowDefinitionDto;
import com.codenameone.office.api.WorkflowStepDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.keys.KeyService;
import com.codenameone.office.server.scim.ScimEndpoint;
import com.codenameone.office.server.workflow.Workflows;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// SCIM provisioning: the bearer token, users and their deactivation, groups and
/// their membership, and groups as share targets and workflow assignees.
@BackendTest(properties = {"office.scim.token=scim-secret-token"})
class ScimTest {
    private static final String AUTH = "Bearer scim-secret-token";

    @Autowired
    private ScimEndpoint scim;
    @Autowired
    private com.codenameone.office.server.scim.Groups groupModel;
    @Autowired
    private JdbcUserDetailsManager users;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Documents documents;
    @Autowired
    private KeyService keys;
    @Autowired
    private Workflows workflows;

    private static Map body(HttpServer.Response r) throws Exception {
        return Json.parseObject(new String(r.getBody(), StandardCharsets.UTF_8));
    }

    private String createUser(String name) throws Exception {
        HttpServer.Response r = scim.createUser(AUTH, "{\"schemas\":[\"" + "urn:ietf:params:scim:schemas:core:2.0:User"
                + "\"],\"userName\":\"" + name + "\",\"active\":true}");
        assertEquals(201, r.getStatus());
        return (String) body(r).get("id");
    }

    @Test
    void scimMembershipsAreStampedWithTheirSource() throws Exception {
        String ann = createUser("ann-scim@office.test");
        String bea = createUser("bea-scim@office.test");
        HttpServer.Response g = scim.createGroup(AUTH, "{\"displayName\":\"Audit\",\"members\":[{\"value\":\""
                + ann + "\"}]}");
        String gid = (String) body(g).get("id");
        assertEquals("scim", groupModel.details(gid, "ann-scim@office.test").getSource());
        assertEquals(ann, groupModel.details(gid, "ann-scim@office.test").getExternalId());
        scim.patchGroup(AUTH, gid, "{\"Operations\":[{\"op\":\"add\",\"path\":\"members\",\"value\":[{\"value\":\""
                + bea + "\"}]}]}");
        assertEquals("scim", groupModel.details(gid, "bea-scim@office.test").getSource());
        scim.patchGroup(AUTH, gid, "{\"Operations\":[{\"op\":\"remove\",\"path\":\"members[value eq \\\""
                + ann + "\\\"]\"}]}");
        assertFalse(groupModel.isMember("Audit", "ann-scim@office.test"));
        assertEquals(null, groupModel.details(gid, "ann-scim@office.test"));
        assertEquals(204, scim.deleteGroup(AUTH, gid).getStatus());
        assertEquals(null, groupModel.details(gid, "bea-scim@office.test"));
    }

    @Test
    void theTokenIsRequired() throws Exception {
        assertEquals(401, scim.listUsers(null, null).getStatus());
        assertEquals(401, scim.listUsers("Bearer scim-secret-tokeX", null).getStatus());
        assertEquals(401, scim.serviceProviderConfig("Bearer scim-secret-token-longer").getStatus());
        assertEquals(200, scim.serviceProviderConfig(AUTH).getStatus());
        assertEquals(2, ((List) body(scim.resourceTypes(AUTH)).get("Resources")).size());
        assertEquals(2, ((List) body(scim.schemas(AUTH)).get("Resources")).size());
    }

    @Test
    void usersAreProvisionedFoundAndDeactivated() throws Exception {
        String id = createUser("Carol-Scim@Office.test");
        assertTrue(accounts.exists("carol-scim@office.test"));
        assertEquals(409, scim.createUser(AUTH, "{\"userName\":\"carol-scim@office.test\"}").getStatus());
        Map found = body(scim.listUsers(AUTH, "userName eq \"carol-scim@office.test\""));
        assertEquals(1, ((Number) found.get("totalResults")).intValue());
        assertEquals(0, ((Number) body(scim.listUsers(AUTH, "userName eq \"nobody@office.test\""))
                .get("totalResults")).intValue());
        assertEquals(200, scim.getUser(AUTH, id).getStatus());
        assertTrue(users.loadUserByUsername("carol-scim@office.test").isEnabled());

        HttpServer.Response p = scim.patchUser(AUTH, id, "{\"schemas\":[\"urn:ietf:params:scim:api:messages:2.0:PatchOp\"],"
                + "\"Operations\":[{\"op\":\"replace\",\"path\":\"active\",\"value\":false}]}");
        assertEquals(Boolean.FALSE, body(p).get("active"));
        assertFalse(users.loadUserByUsername("carol-scim@office.test").isEnabled());
        scim.patchUser(AUTH, id, "{\"Operations\":[{\"op\":\"replace\",\"value\":{\"active\":true}}]}");
        assertTrue(users.loadUserByUsername("carol-scim@office.test").isEnabled());

        assertEquals(204, scim.deleteUser(AUTH, id).getStatus());
        assertEquals(404, scim.getUser(AUTH, id).getStatus());
        assertFalse(users.loadUserByUsername("carol-scim@office.test").isEnabled());
    }

    @Test
    void aGroupShareReachesItsMembersAsTheyChange() throws Exception {
        String owner = Http.account(accounts, "owner-scim");
        String dan = createUser("dan-scim@office.test");
        String eve = createUser("eve-scim@office.test");
        HttpServer.Response g = scim.createGroup(AUTH, "{\"displayName\":\"Legal\",\"members\":[{\"value\":\"" + dan
                + "\"}]}");
        assertEquals(201, g.getStatus());
        String gid = (String) body(g).get("id");
        assertEquals(1, ((Number) body(scim.listGroups(AUTH, "displayName eq \"Legal\"")).get("totalResults"))
                .intValue());

        String doc = documents.create(owner, "Contract", "", true).id();
        documents.share(owner, doc, "group:Legal", Documents.READER);
        assertEquals(Documents.READER, documents.role("dan-scim@office.test", doc));
        refused(() -> documents.role("eve-scim@office.test", doc));
        refused(() -> documents.share(owner, doc, "group:NoSuch", Documents.READER));

        keys.publish("eve-scim@office.test", "eve-scim@office.test\t2\tAAAA\tBBBB");
        scim.patchGroup(AUTH, gid, "{\"Operations\":[{\"op\":\"add\",\"path\":\"members\",\"value\":[{\"value\":\""
                + eve + "\"}]}]}");
        assertEquals(Documents.READER, documents.role("eve-scim@office.test", doc));
        assertEquals(1, documents.list("eve-scim@office.test").size());
        assertEquals(1, keys.members(owner, doc).size());
        keys.rotate(owner, doc, 1, "W1\t1\t" + owner + "\teve-scim@office.test\t2\tx\ty");

        scim.patchGroup(AUTH, gid, "{\"Operations\":[{\"op\":\"remove\",\"path\":\"members[value eq \\\"" + dan
                + "\\\"]\"}]}");
        refused(() -> documents.role("dan-scim@office.test", doc));
        assertEquals(204, scim.deleteGroup(AUTH, gid).getStatus());
        refused(() -> documents.role("eve-scim@office.test", doc));
    }

    @Test
    void aGroupStepIsDecidedByItsMembersNotByARoleOfThatName() throws Exception {
        String fin = createUser("fin-scim@office.test");
        createUser("other-scim@office.test");
        scim.createGroup(AUTH, "{\"displayName\":\"Finance\",\"members\":[{\"value\":\"" + fin + "\"}]}");
        workflows.define("admin@office.test", new WorkflowDefinitionDto("", "scim-flow", "Spend", Arrays.asList(
                new WorkflowStepDto("Finance", "group:Finance", "", "", "", 0))));
        String id = workflows.start("emp@office.test", new StartWorkflowDto("doc-scim", "scim-flow", "", "h")).id();
        refused(() -> workflows.decide("other-scim@office.test", "Finance"::equals, id,
                new DecisionDto("approve", "", "", "")));
        assertEquals("approved", workflows.decide("fin-scim@office.test", r -> false, id,
                new DecisionDto("approve", "", "", "")).state());
    }

    interface Call {
        void run() throws Exception;
    }

    private static void refused(Call c) {
        try {
            c.run();
            fail("expected a refusal");
        } catch (Exception expected) {
            assertTrue(expected.getMessage() != null);
        }
    }
}
