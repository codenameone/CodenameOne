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

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.SecurityMockMvcRequestPostProcessors.jwt;
import static com.codenameone.office.server.Http.as;
import static com.codenameone.office.server.Http.json;
import static com.codenameone.office.server.Http.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Help > Contact Us on the server: a person's own conversation, the administrators' side of
/// every conversation, the unread counts each side sees, and who may reach which.
@BackendTest
class SupportChatTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private static MockRequestBuilder admin(MockRequestBuilder r) {
        return r.with(jwt().subject("support-admin@office.test").authorities("ROLE_USER", "ROLE_ADMIN"));
    }

    private static String message(String owner, String body) {
        return "{\"owner\":" + (owner == null ? "null" : "\"" + owner + "\"") + ",\"body\":\"" + body
                + "\",\"client\":\"Quantum Office on test\"}";
    }

    private int unread(String user) throws Exception {
        Map s = Json.parseObject(Http.body(mvc, as(get("/api/support/status"), user)));
        return ((Number) s.get("unread")).intValue();
    }

    private Map conversationOf(String owner) throws Exception {
        for (Object o : (List) Json.parse(Http.body(mvc, admin(get("/api/admin/support"))))) {
            Map c = (Map) o;
            if (owner.equals(c.get("owner"))) {
                return c;
            }
        }
        return null;
    }

    @Test
    void aPersonWritesSupportAnswersAndEachSideSeesWhatIsUnread() throws Exception {
        String ann = Http.account(accounts, "support-ann");
        assertEquals(200, status(mvc, as(json(post("/api/support/messages"), message(null, "My chart vanished")),
                ann)));
        Map c = conversationOf(ann);
        assertEquals("My chart vanished", c.get("lastBody"));
        assertEquals(1, ((Number) c.get("unread")).intValue(), "support has one to read");
        assertEquals("Quantum Office on test", c.get("client"), "what the person runs, for the answer");

        // reading it clears the administrators' count
        List thread = (List) Json.parse(Http.body(mvc, admin(get("/api/admin/support/messages?user=" + ann))));
        assertEquals(1, thread.size());
        assertEquals(0, ((Number) conversationOf(ann).get("unread")).intValue());

        assertEquals(200, status(mvc, admin(json(post("/api/admin/support/messages"),
                message(ann, "Which document?")))));
        assertEquals(1, unread(ann), "the person sees the answer waiting");
        List mine = (List) Json.parse(Http.body(mvc, as(get("/api/support/messages"), ann)));
        assertEquals(2, mine.size());
        assertEquals(Boolean.TRUE, ((Map) mine.get(1)).get("fromSupport"));
        assertEquals(0, unread(ann), "reading the conversation clears it");
    }

    @Test
    void anAdministratorStartsAConversationOnlyWithARealAccount() throws Exception {
        String bob = Http.account(accounts, "support-bob");
        assertEquals(200, status(mvc, admin(json(post("/api/admin/support/messages"),
                message(bob, "Your plan was renewed")))));
        assertEquals(1, unread(bob));
        assertEquals(404, status(mvc, admin(json(post("/api/admin/support/messages"),
                message("nobody@office.test", "Hello")))));
        assertEquals(400, status(mvc, admin(json(post("/api/admin/support/messages"), message(null, "Hello")))));
    }

    @Test
    void peopleReachOnlyTheirOwnConversationAndKeysReachNone() throws Exception {
        String cy = Http.account(accounts, "support-cy");
        String dee = Http.account(accounts, "support-dee");
        assertEquals(200, status(mvc, as(json(post("/api/support/messages"), message(null, "Private")), cy)));
        // the owner field is ignored: a person writes only in their own conversation
        assertEquals(200, status(mvc, as(json(post("/api/support/messages"), message(cy, "Spoofed")), dee)));
        List cys = (List) Json.parse(Http.body(mvc, as(get("/api/support/messages"), cy)));
        assertEquals(1, cys.size(), "dee's message did not land in cy's conversation");
        assertFalse(Http.body(mvc, as(get("/api/support/messages"), dee)).contains("Private"));
        // the administrators' side is theirs alone
        assertEquals(403, status(mvc, as(get("/api/admin/support"), dee)));
        assertEquals(403, status(mvc, as(get("/api/admin/support/messages?user=" + cy), dee)));
        assertEquals(403, status(mvc, as(json(post("/api/admin/support/messages"), message(cy, "Hi")), dee)));
        assertEquals(401, status(mvc, get("/api/support/messages")));
        // a key speaks for a script, which has nothing to say to support
        Map key = Json.parseObject(Http.body(mvc, as(json(post("/api/apikeys"),
                "{\"name\":\"ci\",\"scopes\":\"documents:read\",\"documentId\":\"\"}"), cy)));
        assertEquals(403, status(mvc, get("/api/support/messages")
                .header("Authorization", "Bearer " + key.get("secret"))));
    }

    @Test
    void anEmptyMessageIsRefusedAndTooManyUnansweredAreHeldBack() throws Exception {
        String eve = Http.account(accounts, "support-eve");
        assertEquals(400, status(mvc, as(json(post("/api/support/messages"), message(null, "   ")), eve)));
        int code = 200;
        int sent = 0;
        while (code == 200 && sent < 100) {
            code = status(mvc, as(json(post("/api/support/messages"), message(null, "Again " + sent)), eve));
            sent++;
        }
        assertEquals(429, code, "a flood is held back until support answers");
        assertTrue(sent > 3, "a few messages in a row are fine: " + sent);
    }
}
