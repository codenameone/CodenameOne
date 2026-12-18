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
import com.codenameone.office.server.account.FederatedAccounts;
import com.codenameone.office.server.scim.JoinRequest;
import com.codenameone.office.server.scim.JoinRequestRepository;
import com.codenameone.office.server.workflow.Submission;
import com.codenameone.office.server.workflow.SubmissionRepository;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Deleting one's own account takes the account and everything it owns with it.
@BackendTest
class AccountDeletionTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private OfficeDocumentRepository documents;
    @Autowired
    private FederatedAccounts federated;
    @Autowired
    private com.codename1.backend.security.core.userdetails.JdbcUserDetailsManager users;
    @Autowired
    private SubmissionRepository submissions;
    @Autowired
    private JoinRequestRepository requests;

    private String create(String owner, String title) throws Exception {
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/documents"),
                "{\"title\":\"" + title + "\",\"data\":\"AAEC\"}"), owner)));
        return (String) made.get("id");
    }

    private static String request(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    @Test
    void deletingAnAccountTakesItsDocumentsAndItsSharesWithIt() throws Exception {
        String alice = Http.account(accounts, "alice-gone");
        String bob = Http.account(accounts, "bob-stays");
        String hers = create(alice, "Hers");
        String his = create(bob, "His");
        assertEquals(200, status(mvc, as(json(put("/api/documents/" + his + "/shares"),
                "{\"username\":\"" + alice + "\",\"role\":\"editor\"}"), bob)));

        // not without saying which account, and not without its password
        assertEquals(400, status(mvc, as(json(post("/api/account/delete"), request(bob, Http.PASSWORD)), alice)));
        assertEquals(403, status(mvc, as(json(post("/api/account/delete"), request(alice, "not-it")), alice)));
        assertTrue(accounts.exists(alice));

        assertEquals(200, status(mvc, as(json(post("/api/account/delete"), request(alice, Http.PASSWORD)), alice)));
        assertFalse(accounts.exists(alice), "the account is still there");
        assertNull(documents.findById(hers), "her document outlived her account");
        // bob's document is his, and no longer lists her
        assertEquals(200, status(mvc, as(get("/api/documents/" + his + "/content"), bob)));
        assertFalse(Http.body(mvc, as(get("/api/documents/" + his + "/shares"), bob)).contains(alice),
                "a share to the deleted account is left");
        // the address is free again
        assertEquals(alice, Http.account(accounts, "alice-gone"));
    }

    /// Linking a provider to an account that has a password does not make the password
    /// optional: only an account the provider created has none to give.
    @Test
    void anAccountWithAPasswordGivesItEvenWhenAProviderIsLinked() throws Exception {
        String carol = Http.account(accounts, "carol-linked");
        assertTrue(federated.link("idp", "subject-carol", carol));
        assertEquals(403, status(mvc, as(json(post("/api/account/delete"), request(carol, "")), carol)));
        assertTrue(accounts.exists(carol));
        assertEquals(200, status(mvc, as(json(post("/api/account/delete"), request(carol, Http.PASSWORD)), carol)));

        String carolStays = Http.account(accounts, "carol-stays");
        String dave = "dave-federated@office.test";
        accounts.createFederated(dave);
        assertTrue(federated.link("idp", "subject-dave", dave));
        // an administrator changing its roles keeps the mark, or it could never be deleted
        assertEquals(3, Accounts.rolesOf(users.loadUserByUsername(dave), true).length, "the no-password mark was lost");
        assertEquals(2, Accounts.rolesOf(users.loadUserByUsername(dave), false).length);
        assertEquals(1, Accounts.rolesOf(users.loadUserByUsername(carolStays), false).length);
        assertEquals(200, status(mvc, as(json(post("/api/account/delete"), request(dave, "")), dave)));
        assertFalse(accounts.exists(dave));
    }

    /// An API key acts for its owner, and deleting the owner is not something a key
    /// in a script may do.
    @Test
    void anApiKeyCannotDeleteItsOwnersAccount() throws Exception {
        String erin = Http.account(accounts, "erin-keyed");
        Map made = Json.parseObject(Http.body(mvc, as(json(post("/api/apikeys"),
                "{\"name\":\"ci\",\"scopes\":\"documents:read documents:write workflows admin\",\"documentId\":\"\"}"),
                erin)));
        String secret = (String) made.get("secret");
        assertTrue(secret != null, "no key was made: " + made);
        assertEquals(403, status(mvc, json(post("/api/account/delete"), request(erin, Http.PASSWORD))
                .header("Authorization", "Bearer " + secret)));
        assertTrue(accounts.exists(erin), "an API key deleted the account");
    }

    @Test
    void whatTheAccountHandedInAndAskedForGoesWithIt() throws Exception {
        String frank = Http.account(accounts, "frank-rows");
        Submission handed = new Submission();
        handed.setId("sub-frank");
        handed.setAt(java.time.Instant.now());
        handed.setSubmitter(frank);
        submissions.insert(handed);
        JoinRequest asked = new JoinRequest();
        asked.setId("join-frank");
        asked.setGroupId("some-group");
        asked.setUsername(frank);
        requests.insert(asked);

        assertEquals(200, status(mvc, as(json(post("/api/account/delete"), request(frank, Http.PASSWORD)), frank)));
        assertNull(submissions.findById("sub-frank"), "a submission names a deleted account");
        assertNull(requests.findById("join-frank"), "a join request names a deleted account");
    }
}
