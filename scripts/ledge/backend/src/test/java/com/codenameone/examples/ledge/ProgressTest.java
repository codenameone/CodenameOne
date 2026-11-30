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
package com.codenameone.examples.ledge;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.ledge.account.Accounts;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Achievements, worked out from replayed runs and level progress.
@BackendTest
class ProgressTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RunTicketRepository tickets;

    @Test
    void achievementsFollowTheRunsAPlayerHasHad() throws Exception {
        String who = Api.player(accounts, "achiever");
        Map before = byId(Api.list(mvc, Api.as(get("/api/achievements"), who)));
        assertFalse((Boolean) ((Map) before.get("first-clear")).get("unlocked"));
        assertEquals(0L, Api.number((Map) before.get("clear-10"), "progress"));
        Api.play(mvc, tickets, who, 0);
        Api.play(mvc, tickets, who, 1);
        Map after = byId(Api.list(mvc, Api.as(get("/api/achievements"), who)));
        assertTrue((Boolean) ((Map) after.get("first-clear")).get("unlocked"));
        Map climber = (Map) after.get("clear-10");
        assertFalse((Boolean) climber.get("unlocked"));
        assertEquals(2L, Api.number(climber, "progress"));
        assertEquals(10L, Api.number(climber, "goal"));
        assertEquals(12L, Api.number((Map) after.get("world-1-3star"), "goal"));
        assertEquals(0L, Api.number((Map) after.get("daily-1"), "progress"));
    }

    private static Map byId(List achievements) {
        Map out = new java.util.HashMap();
        for (Object a : achievements) {
            out.put(((Map) a).get("id"), a);
        }
        return out;
    }
}
