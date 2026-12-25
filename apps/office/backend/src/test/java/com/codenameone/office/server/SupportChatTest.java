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
import com.codename1.backend.messaging.support.SupportService;
import com.codename1.backend.messaging.support.SupportMessage;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.office.server.account.Accounts;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Help > Contact Us on the server: Codename One's support desk mounted at `/support`, where a
/// signed-in person chats as their account, the server's administrators answer from the
/// inbox, nobody else reaches the inbox or another person's conversation, and deleting an
/// account erases what it said.
@BackendTest
class SupportChatTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private SupportService desk;

    private static MockRequestBuilder admin(MockRequestBuilder r) {
        return r.with(jwt().subject("support-admin@office.test").authorities("ROLE_USER", "ROLE_ADMIN"));
    }

    // starts the person's conversation and answers its id
    private String start(String user) throws Exception {
        String r = Http.body(mvc, as(json(post("/support/api/conversations"), "{}"), user));
        return (String) Json.parseObject(r).get("id");
    }

    private int say(String user, String id, String text) throws Exception {
        return status(mvc, as(json(post("/support/api/conversations/" + id + "/messages"),
                "{\"text\":\"" + text + "\"}"), user));
    }

    @Test
    void aPersonWritesAndAnAdministratorAnswersFromTheInbox() throws Exception {
        String ann = Http.account(accounts, "support-ann");
        String id = start(ann);
        assertEquals(32, id.length(), id);
        assertEquals(200, say(ann, id, "My chart vanished"));

        // the conversation is the account's, not an anonymous visitor's
        assertEquals(ann, desk.get(id).getAccount());
        String inbox = Http.body(mvc, admin(get("/support/agent/conversations")));
        assertTrue(inbox.contains(id), inbox);
        assertTrue(Http.body(mvc, admin(get("/support/agent/conversations/" + id))).contains("My chart vanished"));

        assertEquals(200, status(mvc, admin(json(post("/support/agent/conversations/" + id + "/messages"),
                "{\"text\":\"Which document?\"}"))));
        String mine = Http.body(mvc, as(get("/support/api/conversations/" + id + "?after=0"), ann));
        assertTrue(mine.contains("Which document?"), mine);
    }

    @Test
    void peopleReachOnlyTheirOwnConversationAndOnlyAdministratorsTheInbox() throws Exception {
        String cy = Http.account(accounts, "support-cy");
        String dee = Http.account(accounts, "support-dee");
        String id = start(cy);
        assertEquals(200, say(cy, id, "Private"));
        // knowing the id is not enough once a conversation belongs to an account
        assertEquals(403, status(mvc, as(get("/support/api/conversations/" + id), dee)));
        assertEquals(403, say(dee, id, "Spoofed"));
        assertEquals(401, status(mvc, get("/support/api/conversations/" + id)));
        // the team is the server's administrators
        assertEquals(401, status(mvc, as(get("/support/agent/conversations"), dee)));
        assertEquals(401, status(mvc, get("/support/agent/conversations")));
        // a key speaks for a script, never for a person at the desk
        Map key = Json.parseObject(Http.body(mvc, as(json(post("/api/apikeys"),
                "{\"name\":\"ci\",\"scopes\":\"documents:read\",\"documentId\":\"\"}"), cy)));
        assertEquals(401, status(mvc, get("/support/agent/conversations")
                .header("Authorization", "Bearer " + key.get("secret"))));
        assertEquals(401, status(mvc, get("/support/api/conversations/" + id)
                .header("Authorization", "Bearer " + key.get("secret"))));
    }

    @Test
    void deletingAnAccountErasesItsConversation() throws Exception {
        String eve = Http.account(accounts, "support-eve");
        String id = start(eve);
        assertEquals(200, say(eve, id, "My card ends in 4242"));
        assertEquals(200, status(mvc, as(json(post("/api/account/delete"),
                "{\"email\":\"" + eve + "\",\"password\":\"" + Http.PASSWORD + "\"}"), eve)));
        assertNull(desk.get(id).getAccount());
        for (SupportMessage m : desk.getStore().messages(id, 0)) {
            assertFalse(m.getText().contains("4242"), m.getText());
        }
        String inbox = Http.body(mvc, admin(get("/support/agent/conversations?status=all")));
        assertFalse(inbox.contains(eve), inbox);
    }
}
