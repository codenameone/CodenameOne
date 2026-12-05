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
import com.codenameone.office.api.RegisterDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.workflow.LtiJwksEndpoint;
import org.junit.jupiter.api.Test;

import java.io.File;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A private server on the default profile, as a jar started with no profile runs, with no Office property at all: it boots
/// on its defaults, the first account registered becomes the administrator even though
/// registration defaults to invite-only, the second is refused until invited, and the LTI
/// tool publishes a key it generated.
@BackendTest(profile = "default", properties = {"cn1.datasource.url=jdbc:sqlite:target/first-run.db"})
class FirstRunTest {
    static {
        new File("target/first-run.db").delete();
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private LtiJwksEndpoint keys;

    @Test
    void firstAccountIsTheAdministratorAndTheSecondIsNot() throws Exception {
        accounts.register(new RegisterDto("owner@private.test", "long-enough-pass"));
        assertEquals(403, Http.status(mvc, Http.as(get("/api/settings"), "owner@private.test")),
                "the test token carries only the user role");
        assertTrue(accounts.isAdmin("owner@private.test"));
        int refused = 0;
        try {
            accounts.register(new RegisterDto("second@private.test", "long-enough-pass"));
        } catch (com.codename1.backend.ResponseStatusException expected) {
            refused = expected.getStatus();
        }
        assertEquals(403, refused, "invite-only after the first account");
        assertNotNull(keys.tool("c"), "the tool key is generated with no key file");
    }
}
