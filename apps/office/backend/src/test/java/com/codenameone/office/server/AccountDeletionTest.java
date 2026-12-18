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
}
