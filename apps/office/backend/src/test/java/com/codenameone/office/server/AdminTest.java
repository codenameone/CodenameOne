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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.account.DemoAccounts;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// `/api/admin`: only an administrator reaches it; health reports the server's version,
/// database and account totals; storage is attributed to each owner; the account list
/// is searchable; disabling an account stops it signing in, and an administrator cannot
/// lock themselves out.
@BackendTest
class AdminTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private OfficeDocumentRepository documents;

    private static MockRequestBuilder admin(MockRequestBuilder r) {
        return r.with(jwt().subject(DemoAccounts.ALICE).authorities("ROLE_USER", "ROLE_ADMIN"));
    }

    @Test
    void onlyAnAdministratorReachesIt() throws Exception {
        String user = Http.account(accounts, "admin-outsider");
        assertEquals(403, Http.status(mvc, as(get("/api/admin/health"), user)));
        assertEquals(403, Http.status(mvc, as(get("/api/admin/storage"), user)));
        assertEquals(403, Http.status(mvc, as(get("/api/admin/users"), user)));
        assertEquals(403, Http.status(mvc, json(as(post("/api/admin/users"), user),
                "{\"name\":\"" + user + "\",\"enabled\":true,\"admin\":true}")));
        assertEquals(401, Http.status(mvc, get("/api/admin/health")));
    }

    @Test
    void healthReportsTheServer() throws Exception {
        Http.account(accounts, "admin-health");
        String body = Http.body(mvc, admin(get("/api/admin/health")));
        assertTrue(body.indexOf("\"databaseOk\":true") >= 0, body);
        assertTrue(body.indexOf("\"version\":\"") >= 0, body);
        assertTrue(body.indexOf("\"database\":\"") >= 0, body);
        assertFalse(body.indexOf("\"users\":0,") >= 0, body);
    }

    @Test
    void storageIsAttributedToItsOwner() throws Exception {
        String user = Http.account(accounts, "admin-storage");
        OfficeDocument d = new OfficeDocument();
        d.setId("admin-storage-doc");
        d.setOwner(user);
        d.setTitle("Budget");
        d.setData("0123456789");
        documents.save(d);
        String body = Http.body(mvc, admin(get("/api/admin/storage")));
        assertTrue(body.indexOf("{\"name\":\"" + user + "\",\"documents\":1,\"bytes\":16}") >= 0, body);
        String listed = Http.body(mvc, admin(get("/api/admin/users?q=admin-storage")));
        assertTrue(listed.indexOf("\"documents\":1") >= 0, listed);
    }

    @Test
    void searchFindsAccountsByName() throws Exception {
        String user = Http.account(accounts, "admin-search-target");
        String body = Http.body(mvc, admin(get("/api/admin/users?q=SEARCH-TARGET")));
        assertTrue(body.indexOf(user) >= 0, body);
        assertTrue(body.indexOf("\"enabled\":true,\"admin\":false") >= 0, body);
        String none = Http.body(mvc, admin(get("/api/admin/users?q=nobody-matches-this")));
        assertEquals("[]", none.trim());
    }

    @Test
    void disablingStopsSignInAndRolesChange() throws Exception {
        String user = Http.account(accounts, "admin-disable");
        Http.token(mvc, user, Http.PASSWORD);
        String promoted = Http.body(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"" + user + "\",\"enabled\":true,\"admin\":true}")));
        assertTrue(promoted.indexOf("\"admin\":true") >= 0, promoted);
        assertTrue(accounts.isAdmin(user));
        String off = Http.body(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"" + user + "\",\"enabled\":false,\"admin\":false}")));
        assertTrue(off.indexOf("\"enabled\":false,\"admin\":false") >= 0, off);
        assertFalse(accounts.isAdmin(user));
        assertThrows(IllegalStateException.class, () -> Http.token(mvc, user, Http.PASSWORD));
        assertEquals(200, Http.status(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"" + user + "\",\"enabled\":true,\"admin\":false}"))));
        Http.token(mvc, user, Http.PASSWORD);
    }

    @Test
    void anAdministratorCannotLockThemselvesOut() throws Exception {
        assertEquals(409, Http.status(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"" + DemoAccounts.ALICE + "\",\"enabled\":false,\"admin\":true}"))));
        assertEquals(409, Http.status(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"" + DemoAccounts.ALICE + "\",\"enabled\":true,\"admin\":false}"))));
        assertEquals(404, Http.status(mvc, admin(json(post("/api/admin/users"),
                "{\"name\":\"nobody@office.test\",\"enabled\":true,\"admin\":false}"))));
    }
}
