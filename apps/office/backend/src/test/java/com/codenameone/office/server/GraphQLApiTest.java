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
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `/api/graphql`: queries, mutations, variables and fragments over the same
/// services as REST, scopes checked per field, end-to-end content refused while
/// its metadata answers, and the depth limit.
@BackendTest
class GraphQLApiTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private com.codenameone.office.server.workflow.Workflows workflows;

    private static String quote(String s) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\');
            }
            out.append(c == '\n' ? ' ' : c);
        }
        return out.append('"').toString();
    }

    private Map gql(MockRequestBuilder base, String query, String variables) throws Exception {
        String body = "{\"query\":" + quote(query)
                + (variables == null ? "" : ",\"variables\":" + variables) + "}";
        return Json.parseObject(Http.body(mvc, json(base, body)));
    }

    private Map asUser(String user, String query, String variables) throws Exception {
        return gql(as(post("/api/graphql"), user), query, variables);
    }

    private Map withKey(String key, String query) throws Exception {
        return gql(post("/api/graphql").header("Authorization", "Bearer " + key), query, null);
    }

    private String key(String owner, String scopes, String documentId) throws Exception {
        String body = "{\"name\":\"gql\",\"scopes\":\"" + scopes + "\",\"documentId\":\""
                + documentId + "\"}";
        return (String) Json.parseObject(Http.body(mvc, as(json(post("/api/apikeys"), body),
                owner))).get("secret");
    }

    private static Map data(Map result) {
        assertNull(result.get("errors"), "unexpected errors: " + result);
        return (Map) result.get("data");
    }

    private static String firstError(Map result) {
        List errors = (List) result.get("errors");
        assertNotNull(errors, "expected an error: " + result);
        return (String) ((Map) errors.get(0)).get("message");
    }

    @Test
    void queriesMutationsVariablesAndFragments() throws Exception {
        String alice = Http.account(accounts, "alice-gql");
        Map made = data(asUser(alice,
                "mutation($t: String!) { createDocument(title: $t, content: \"hello\") { id kind } }",
                "{\"t\":\"Plan.docx\"}"));
        Map doc = (Map) made.get("createDocument");
        String id = (String) doc.get("id");
        assertEquals("docx", doc.get("kind"));
        data(asUser(alice, "mutation { updateText(id: \"" + id + "\", content: \"bye\") { id } }",
                null));
        Map read = data(asUser(alice,
                "query($id: ID!) { document(id: $id) { ...Meta content members { username } } }"
                        + " fragment Meta on Document { id title owner endToEnd }",
                "{\"id\":\"" + id + "\"}"));
        Map d = (Map) read.get("document");
        assertEquals("Plan.docx", d.get("title"));
        assertEquals("bye", d.get("content"));
        assertEquals(Boolean.FALSE, d.get("endToEnd"));
        List all = (List) data(asUser(alice, "{ documents { id } myApprovals { id } }", null))
                .get("documents");
        assertTrue(all.size() >= 1);
    }

    private String document(String owner, String title) throws Exception {
        return (String) Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"" + title + "\",\"data\":\"AAEC\"}"), owner))).get("id");
    }

    @Test
    void anApprovalIsStartedOnlyOnADocumentTheCallerHolds() throws Exception {
        String alice = Http.account(accounts, "alice-gqlflow");
        String bob = Http.account(accounts, "bob-gqlflow");
        workflows.define("admin@office.test", new com.codenameone.office.api.WorkflowDefinitionDto("",
                "gql-flow", "Flow", java.util.Arrays.asList(
                        new com.codenameone.office.api.WorkflowStepDto("Owner", "user:" + alice, "", "", "", 0))));
        String hers = document(alice, "Hers");
        String other = document(alice, "Other");
        String start = "{\"documentId\":\"%s\",\"documentType\":\"gql-flow\",\"fields\":\"\","
                + "\"versionHash\":\"h\"}";
        // somebody else's document: not over REST, not over GraphQL
        assertEquals(404, Http.status(mvc, as(json(post("/api/workflows"), String.format(start, hers)), bob)));
        assertNotNull(firstError(asUser(bob, "mutation { startApproval(documentId: \"" + hers
                + "\", documentType: \"gql-flow\") { id } }", null)));
        // a file the server never held is still the caller's to route
        assertEquals(200, Http.status(mvc, as(json(post("/api/workflows"),
                String.format(start, "a-local-file")), bob)));
        Map made = (Map) data(asUser(alice, "mutation { startApproval(documentId: \"" + other
                + "\", documentType: \"gql-flow\") { id } }", null)).get("startApproval");
        String approval = (String) made.get("id");

        // a key limited to one document does not decide another document's approval
        String limited = key(alice, "workflows", hers);
        String decide = "mutation { decide(id: \"" + approval + "\", decision: \"approve\") { id } }";
        assertTrue(firstError(withKey(limited, decide)).indexOf("another document") >= 0);
        assertNotNull(data(withKey(key(alice, "workflows", other), decide)).get("decide"));
    }

    @Test
    void scopesAreCheckedPerField() throws Exception {
        String bob = Http.account(accounts, "bob-gql");
        String reader = key(bob, "documents:read", "");
        assertNotNull(data(withKey(reader, "{ documents { id } }")).get("documents"));
        assertTrue(firstError(withKey(reader, "{ myApprovals { id } }"))
                .indexOf("workflows") >= 0);
        assertTrue(firstError(withKey(reader,
                "mutation { createDocument(title: \"x\") { id } }")).indexOf("documents:write") >= 0);
        String flows = key(bob, "workflows", "");
        assertTrue(firstError(withKey(flows, "{ documents { id } }"))
                .indexOf("documents:read") >= 0);
    }

    @Test
    void endToEndContentIsRefusedButMetadataAnswers() throws Exception {
        String carol = Http.account(accounts, "carol-gql");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"Secret\",\"data\":\"RTEJAAEC\",\"endToEnd\":true}"), carol)));
        String id = (String) made.get("id");
        Map result = asUser(carol, "{ document(id: \"" + id + "\") { title endToEnd content } }",
                null);
        assertTrue(firstError(result).indexOf("end-to-end") >= 0);
        Map d = (Map) ((Map) result.get("data")).get("document");
        // a title sent in the clear for an end-to-end document is never stored
        assertEquals(com.codenameone.office.server.documents.Documents.ENCRYPTED_TITLE, d.get("title"));
        assertEquals(Boolean.TRUE, d.get("endToEnd"));
        assertTrue(firstError(asUser(carol, "mutation { updateText(id: \"" + id
                + "\", content: \"x\") { id } }", null)).indexOf("end-to-end") >= 0);
    }

    @Test
    void aDeepQueryIsRefused() throws Exception {
        String dan = Http.account(accounts, "dan-gql");
        Map result = asUser(dan, "{ documents { members { username } } __schema { types { fields {"
                + " type { ofType { ofType { ofType { name } } } } } } } }", null);
        assertNotNull(result.get("errors"), "depth limit: " + result);
        assertNull(result.get("data") instanceof Map
                ? ((Map) result.get("data")).get("documents") : null);
    }
}
