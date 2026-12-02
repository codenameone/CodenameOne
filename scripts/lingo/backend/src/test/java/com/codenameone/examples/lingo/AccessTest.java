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
package com.codenameone.examples.lingo;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.lingo.account.Accounts;
import com.codenameone.examples.lingo.account.DemoAccounts;
import com.codenameone.examples.lingo.live.LiveTickets;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcResultMatchers.jsonPath;
import static com.codename1.backend.test.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// Who may call what, with tokens earned by signing in: these go through the
/// decoder and the role lookup the app's own requests go through.
@BackendTest
class AccessTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private LiveTickets tickets;

    private MockRequestBuilder as(MockRequestBuilder request, String token) {
        return request.header("Host", SignIn.HOST).header("Authorization", "Bearer " + token);
    }

    @Test
    void eachRoleReachesItsOwnPartOfTheApi() throws Exception {
        String learner = SignIn.token(mvc, DemoAccounts.LEARNER, DemoAccounts.PASSWORD);
        String creator = SignIn.token(mvc, DemoAccounts.CREATOR, DemoAccounts.PASSWORD);

        mvc.perform(as(get("/api/me"), learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.learner").value(true))
                .andExpect(jsonPath("$.creator").value(false));
        mvc.perform(as(get("/api/me/stats"), learner)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyGoal").value(50));
        mvc.perform(as(get("/api/studio"), learner)).andExpect(status().isForbidden());

        mvc.perform(as(get("/api/studio"), creator)).andExpect(status().isOk())
                .andExpect(jsonPath("$.courses.length()").value(2))
                .andExpect(jsonPath("$.sessions.length()").value(3));
    }

    @Test
    void aNewAccountIsALearner() throws Exception {
        String username = People.learner(accounts, "newcomer");
        String token = SignIn.token(mvc, username, People.PASSWORD);
        mvc.perform(as(get("/api/courses"), token)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("spanish-travel"));
        mvc.perform(as(get("/api/studio"), token)).andExpect(status().isForbidden());
    }

    @Test
    void certificatesAreCheckedWithoutSigningIn() throws Exception {
        mvc.perform(get("/api/verify/nonexistent")).andExpect(status().isOk())
                .andExpect(jsonPath("$.found").value(false));
        mvc.perform(get("/api/courses")).andExpect(status().isUnauthorized());
    }

    @Test
    void aLiveTicketIsGoodOnce() throws Exception {
        String learner = SignIn.token(mvc, DemoAccounts.LEARNER, DemoAccounts.PASSWORD);
        mvc.perform(post("/api/live/ticket")).andExpect(status().isUnauthorized());
        String body = mvc.perform(as(post("/api/live/ticket"), learner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(30))
                .andReturn().getResponse().getContentAsString();
        String ticket = (String) com.codename1.backend.Json.parseObject(body).get("ticket");
        assertEquals(DemoAccounts.LEARNER, tickets.redeem(ticket));
        assertNull(tickets.redeem(ticket));
        assertNull(tickets.redeem("not-a-ticket"));
    }

    @Test
    void onlyAnAdminMakesACreator() throws Exception {
        String username = People.learner(accounts, "teacher");
        String learner = SignIn.token(mvc, DemoAccounts.LEARNER, DemoAccounts.PASSWORD);
        String creator = SignIn.token(mvc, DemoAccounts.CREATOR, DemoAccounts.PASSWORD);
        String admin = SignIn.token(mvc, DemoAccounts.ADMIN, DemoAccounts.PASSWORD);
        String change = "{\"username\":\"" + username
                + "\",\"learner\":true,\"creator\":true,\"admin\":false,\"suspended\":false}";

        mvc.perform(as(get("/api/admin/accounts"), learner)).andExpect(status().isForbidden());
        mvc.perform(Http.body(as(post("/api/admin/accounts"), creator), change))
                .andExpect(status().isForbidden());

        mvc.perform(as(get("/api/admin/accounts"), admin)).andExpect(status().isOk());
        mvc.perform(Http.body(as(post("/api/admin/accounts"), admin), change))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creator").value(true))
                .andExpect(jsonPath("$.learner").value(true));
        String teacher = SignIn.token(mvc, username, People.PASSWORD);
        mvc.perform(as(get("/api/studio"), teacher)).andExpect(status().isOk());

        // An admin cannot take away their own admin role.
        mvc.perform(Http.body(as(post("/api/admin/accounts"), admin), "{\"username\":\""
                + DemoAccounts.ADMIN + "\",\"learner\":false,\"creator\":true,"
                + "\"admin\":false,\"suspended\":false}"))
                .andExpect(status().isBadRequest());
    }
}
