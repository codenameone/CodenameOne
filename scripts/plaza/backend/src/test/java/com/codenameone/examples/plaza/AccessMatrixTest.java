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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.plaza.account.DemoAccounts;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static com.codename1.backend.test.MockMvcRequestBuilders.put;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Who may call each of the paths for preferences, the profile, moderation and
/// administration -- every one of them, with tokens earned by signing in.
///
/// A list and not a sample, because the rule for a path is written once, far
/// from the method it guards, and a path left out of it is open to everybody.
@BackendTest
class AccessMatrixTest {
    /// What any signed-in user may call. `GET` first: those are also asked for
    /// with a member's token, and reading changes nothing.
    private static final String[] SIGNED_IN = {
        "GET /api/account/preferences",
        "GET /api/account/profile",
        "PUT /api/account/preferences",
        "PUT /api/account/profile",
        "POST /api/account/password",
        "POST /api/account/delete",
        "POST /api/account/push",
        "POST /api/account/push/remove",
        "GET /api/people/requests",
        "GET /api/people?q=a",
        "GET /api/notifications",
        "POST /api/people/no-one/follow",
        "POST /api/people/no-one/unfollow",
        "POST /api/people/no-one/accept",
        "POST /api/people/no-one/decline",
        "POST /api/groups",
        "POST /api/groups/no-group/join",
        "POST /api/groups/no-group/leave",
        "POST /api/notifications/read",
    };
    /// What anybody may read, signed in or not: a profile, its lists and the
    /// groups, shown to whoever asks.
    private static final String[] PUBLIC = {
        "GET /api/people/member@plaza.example",
        "GET /api/people/member@plaza.example/followers",
        "GET /api/people/member@plaza.example/following",
        "GET /api/groups",
    };
    /// What a moderator or an admin may call. Nothing is served here yet, so a
    /// path is judged by the door alone: a refusal is a 401 or a 403, and
    /// whatever else it answers got in.
    private static final String[] STAFF = {
        "GET /api/moderation/reports",
        "GET /api/moderation/queue",
        "POST /api/moderation/reports/no-such-report/resolve",
        "POST /api/moderation/posts/no-such-post/hide",
        "POST /api/moderation/post/no-such-post",
    };
    private static final String[] ADMINS = {
        "GET /api/admin/stats",
        "GET /api/admin/stats/series?days=7",
        "GET /api/admin/users",
        "GET /api/admin/users/member@plaza.example",
        "POST /api/admin/users/member@plaza.example/flag",
        "POST /api/admin/users/member@plaza.example/roles",
        "POST /api/admin/users/member@plaza.example/suspend",
    };

    @Autowired
    private MockMvc mvc;

    private static MockRequestBuilder request(String call) {
        int space = call.indexOf(' ');
        String method = call.substring(0, space);
        String path = call.substring(space + 1);
        MockRequestBuilder request = "GET".equals(method) ? get(path)
                : "PUT".equals(method) ? put(path) : post(path);
        return "GET".equals(method) ? request
                : request.contentType("application/json").content("{}");
    }

    private int answer(String call, String token) throws Exception {
        MockRequestBuilder request = request(call).header("Host", SignIn.HOST);
        if (token != null) {
            request = request.header("Authorization", "Bearer " + token);
        }
        return Calls.statusOf(mvc, request);
    }

    private void refused(String[] calls, String token, int status) throws Exception {
        for (int iter = 0; iter < calls.length; iter++) {
            assertEquals(status, answer(calls[iter], token), calls[iter]);
        }
    }

    /// The readers among `calls` get past the door: whatever they answer, it
    /// is not a refusal to say who may ask.
    private void admitted(String[] calls, String token) throws Exception {
        for (int iter = 0; iter < calls.length; iter++) {
            if (calls[iter].startsWith("GET ")) {
                int status = answer(calls[iter], token);
                assertTrue(status != 401 && status != 403, calls[iter] + " answered " + status);
            }
        }
    }

    /// Every call, readers or not, gets past the door.
    private void admittedAll(String[] calls, String token) throws Exception {
        for (int iter = 0; iter < calls.length; iter++) {
            int status = answer(calls[iter], token);
            assertTrue(status != 401 && status != 403, calls[iter] + " answered " + status);
        }
    }

    @Test
    void nothingIsAnsweredWithoutSigningIn() throws Exception {
        refused(SIGNED_IN, null, 401);
        refused(STAFF, null, 401);
        refused(ADMINS, null, 401);
        refused(SIGNED_IN, "not-a-token", 401);
    }

    @Test
    void profilesAndGroupsAreReadWithoutSigningIn() throws Exception {
        for (int iter = 0; iter < PUBLIC.length; iter++) {
            int status = answer(PUBLIC[iter], null);
            assertTrue(status != 401 && status != 403, PUBLIC[iter] + " answered " + status);
        }
    }

    @Test
    void aMemberIsKeptOutOfModerationAndAdministration() throws Exception {
        String member = SignIn.token(mvc, DemoAccounts.MEMBER, DemoAccounts.PASSWORD);
        refused(STAFF, member, 403);
        refused(ADMINS, member, 403);
        admitted(SIGNED_IN, member);
    }

    @Test
    void aModeratorReachesModerationAndIsKeptOutOfAdministration() throws Exception {
        String moderator = SignIn.token(mvc, DemoAccounts.MODERATOR, DemoAccounts.PASSWORD);
        refused(ADMINS, moderator, 403);
        admittedAll(STAFF, moderator);
        admitted(SIGNED_IN, moderator);
    }

    @Test
    void anAdminReachesModerationAndAdministration() throws Exception {
        String admin = SignIn.token(mvc, DemoAccounts.ADMIN, DemoAccounts.PASSWORD);
        admitted(ADMINS, admin);
        admittedAll(STAFF, admin);
        admitted(SIGNED_IN, admin);
    }
}
