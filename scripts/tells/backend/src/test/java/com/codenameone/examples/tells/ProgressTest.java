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
package com.codenameone.examples.tells;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.tells.account.Accounts;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Achievements, worked out from accepted runs.
@BackendTest
class ProgressTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;

    @Test
    void achievementsFollowTheRunsAPlayerHasHad() throws Exception {
        String who = Api.player(accounts, "achiever");
        Map before = byId(Api.list(mvc, Api.as(get("/api/achievements"), who)));
        assertFalse((Boolean) ((Map) before.get("ante-up")).get("unlocked"));
        assertEquals(1L, Api.number((Map) before.get("cosmetics-3"), "progress"));
        Api.submit(mvc, who, "SOLO", 3500, 700);
        Api.played(mvc, who, "TRAINER", 2500, 30, 12, 190, 92);
        Map after = byId(Api.list(mvc, Api.as(get("/api/achievements"), who)));
        assertTrue((Boolean) ((Map) after.get("ante-up")).get("unlocked"));
        assertTrue((Boolean) ((Map) after.get("solo-3000")).get("unlocked"));
        Map captain = (Map) after.get("solo-6000");
        assertFalse((Boolean) captain.get("unlocked"));
        assertEquals(3500L, Api.number(captain, "progress"));
        assertEquals(6000L, Api.number(captain, "goal"));
        assertTrue((Boolean) ((Map) after.get("trainer-10")).get("unlocked"));
        assertTrue((Boolean) ((Map) after.get("grind-10m")).get("unlocked"));
        assertTrue((Boolean) ((Map) after.get("face-90")).get("unlocked"));
        assertFalse((Boolean) ((Map) after.get("royale-10")).get("unlocked"));
        assertEquals(0L, Api.number((Map) after.get("daily-10"), "progress"));
    }

    private static Map byId(List achievements) {
        Map out = new java.util.HashMap();
        for (Object a : achievements) {
            out.put(((Map) a).get("id"), a);
        }
        return out;
    }
}
