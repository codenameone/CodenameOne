/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.plaza;

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.account.DemoAccounts;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// What an admin does about an account: flag it, block it, change its roles,
/// and the record that is kept of each.
@BackendTest
class ModerationTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    private MockRequestBuilder admin(MockRequestBuilder request) {
        return People.asAdmin(request, DemoAccounts.ADMIN);
    }

    @Test
    void anAccountIsFlaggedThenBlockedAndTheRecordSaysWhy() throws Exception {
        String who = People.member(accounts, "troublesome");
        String token = SignIn.token(mvc, who, People.PASSWORD);
        Map before = Calls.json(mvc, admin(get("/api/admin/stats")));

        // A flag says why, and changes nothing the account can do.
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/flag"),
                        "{\"flagged\":true}")))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/flag"),
                        "{\"flagged\":true,\"reason\":\"Rude to two members\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flagged").value(true))
                .andExpect(jsonPath("$.flagReason").value("Rude to two members"))
                .andExpect(jsonPath("$.suspended").value(false));
        mvc.perform(get("/api/me").header("Host", SignIn.HOST)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flagged").value(true));
        Map after = Calls.json(mvc, admin(get("/api/admin/stats")));
        assertEquals(Calls.number(before, "flaggedUsers") + 1, Calls.number(after, "flaggedUsers"));

        // A block is what stops it: the token in hand, and signing in again.
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/suspend"),
                        "{\"suspended\":true,\"reason\":\"And then a third\"}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suspended").value(true));
        mvc.perform(get("/api/me").header("Host", SignIn.HOST)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/account/preferences").header("Host", SignIn.HOST)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        assertEquals(null, SignIn.session(mvc, who, People.PASSWORD));

        // The account's record, newest first: who did what, and why.
        Map detail = Calls.json(mvc, admin(get("/api/admin/users/" + who)));
        assertEquals(who, ((Map) detail.get("user")).get("username"));
        List events = (List) detail.get("events");
        assertEquals(2, events.size());
        Map block = (Map) events.get(0);
        assertEquals("block", block.get("action"));
        assertEquals("And then a third", block.get("reason"));
        assertEquals(DemoAccounts.ADMIN, block.get("by"));
        assertTrue(Calls.number(block, "at") > 0L);
        assertEquals("flag", ((Map) events.get(1)).get("action"));

        // Both are undone, and that is recorded too.
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/suspend"),
                        "{\"suspended\":false}")))
                .andExpect(status().isOk());
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/flag"),
                        "{\"flagged\":false}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flagged").value(false))
                .andExpect(jsonPath("$.flagReason").value(""));
        mvc.perform(get("/api/me").header("Host", SignIn.HOST)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(admin(get("/api/admin/users/" + who)))
                .andExpect(jsonPath("$.events.length()").value(4))
                .andExpect(jsonPath("$.events[0].action").value("unflag"))
                .andExpect(jsonPath("$.events[1].action").value("unblock"));
        mvc.perform(admin(get("/api/admin/users/nobody@test.example")))
                .andExpect(status().isNotFound());
    }

    @Test
    void anAdminWhoWasJustRemovedChangesNobody() throws Exception {
        // Two admins taking each other's role at the same moment were both
        // authorized before either committed. The one whose turn comes second
        // is looked at again inside its transaction, and by then is no admin.
        String first = People.member(accounts, "admin-one");
        String second = People.member(accounts, "admin-two");
        accounts.setRoles(DemoAccounts.ADMIN, first, false, true);
        accounts.setRoles(DemoAccounts.ADMIN, second, false, true);
        accounts.setRoles(first, second, false, false);
        try {
            accounts.setRoles(second, first, false, false);
            fail("an admin who lost the role still withdrew another's");
        } catch (ResponseStatusException refused) {
            assertEquals(403, refused.getStatus());
        }
        try {
            accounts.suspend(second, first, true, "");
            fail("an admin who lost the role still blocked another");
        } catch (ResponseStatusException refused) {
            assertEquals(403, refused.getStatus());
        }
        assertTrue(accounts.describe(first).admin(), "the first admin is one still");
        assertFalse(accounts.describe(first).suspended(), "and is not blocked");
    }

    @Test
    void theDemoDataHasAFlaggedMemberWithAHistory() throws Exception {
        Map detail = Calls.json(mvc, admin(get("/api/admin/users/" + DemoAccounts.FLAGGED_MEMBER)));
        Map user = (Map) detail.get("user");
        assertEquals(Boolean.TRUE, user.get("flagged"));
        assertEquals(DemoAccounts.MODERATOR,
                ((Map) ((List) detail.get("events")).get(0)).get("by"));
        assertEquals("flag", ((Map) ((List) detail.get("events")).get(0)).get("action"));
    }

    @Test
    void aModeratorsRoleIsGrantedAndWithdrawnAndRecorded() throws Exception {
        String who = People.member(accounts, "to-moderate");
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/roles"),
                        "{\"moderator\":true,\"admin\":false}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderator").value(true))
                .andExpect(jsonPath("$.member").value(true));
        mvc.perform(admin(Calls.body(post("/api/admin/users/" + who + "/roles"),
                        "{\"moderator\":false,\"admin\":false}")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.moderator").value(false));
        mvc.perform(admin(get("/api/admin/users/" + who)))
                .andExpect(jsonPath("$.events.length()").value(2))
                .andExpect(jsonPath("$.events[0].by").value(DemoAccounts.ADMIN));
    }
}
