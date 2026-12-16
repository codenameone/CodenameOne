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
import com.codenameone.examples.tells.api.ScoreBounds;
import com.codenameone.examples.tells.domain.RunTicket;
import com.codenameone.examples.tells.repository.RunTicketRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


/// The ticket checks a submitted run is held to, and what an accepted run pays.
@BackendTest
class RunTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RunTicketRepository tickets;

    @Test
    void anAcceptedRunPaysAndCountsAsABest() throws Exception {
        String who = Api.player(accounts, "runner");
        Map result = Api.submit(mvc, who, "SOLO", 5000, 600);
        assertTrue((Boolean) result.get("accepted"));
        assertFalse((Boolean) result.get("flagged"));
        assertTrue((Boolean) result.get("newBest"));
        // A coin per fifty chips finished with, capped at 120.
        assertEquals(100L, Api.number(result, "coinsEarned"));
        assertTrue(Api.number(result, "rank") > 0);
        Map me = Api.json(mvc, Api.as(get("/api/me"), who));
        assertEquals(5000L, Api.number(me, "bestSolo"));
        assertEquals(Accounts.START_COINS + 100L, Api.number(me, "coins"));
        Map lower = Api.submit(mvc, who, "SOLO", 1000, 100);
        assertFalse((Boolean) lower.get("newBest"));
        assertEquals(20L, Api.number(lower, "coinsEarned"));
        assertEquals(5000L, Api.number(lower, "best"));
        Map daily = Api.submit(mvc, who, "DAILY", 150, 60);
        assertEquals(3L + 5, Api.number(daily, "coinsEarned"));
    }

    @Test
    void aTicketIsGoodOnceForItsModeAndUntilItExpires() throws Exception {
        String who = Api.player(accounts, "ticketed");
        String token = Api.ticket(mvc, who, "TRAINER");
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(token, "SOLO", 1000, 10, 0, 60, 1)), who)));
        Api.json(mvc, Api.as(Api.body(post("/api/runs"), Api.run(token, "TRAINER", 1000, 10, 3, 60, 1)), who));
        assertEquals(409, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(token, "TRAINER", 1000, 10, 3, 60, 1)), who)));
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run("no-such-ticket", "TRAINER", 1000, 10, 3, 60, 1)), who)));
        // Somebody else's ticket is as good as none.
        String other = Api.player(accounts, "borrower");
        String theirs = Api.ticket(mvc, other, "TRAINER");
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(theirs, "TRAINER", 1000, 10, 3, 60, 1)), who)));
        String stale = Api.ticket(mvc, who, "SOLO");
        RunTicket t = tickets.findById(stale);
        t.setExpiresAt(Instant.ofEpochMilli(System.currentTimeMillis() - 1000));
        tickets.save(t);
        assertEquals(410, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(stale, "SOLO", 1000, 10, 0, 60, 1)), who)));
        // The royale is dealt by the server and never submitted.
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs/start"),
                "{\"mode\":\"ROYALE\"}"), who)));
    }

    @Test
    void anImpossibleScoreIsRefusedAndASuspiciousOneFlagged() throws Exception {
        String who = Api.player(accounts, "cheater");
        String token = Api.ticket(mvc, who, "SOLO");
        // Nobody ends with more than every chip on the table.
        Map refused = Api.json(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(token, "SOLO", ScoreBounds.MAX_CHIPS + 1, 10, 5, 60, 20)), who));
        assertFalse((Boolean) refused.get("accepted"));
        assertEquals(0L, Api.number(refused, "rank"));
        assertTrue(((String) refused.get("message")).length() > 0);
        assertEquals(0L, Api.number(Api.json(mvc, Api.as(get("/api/me"), who)), "runs"));
        // Nor wins chips without winning a hand, nor deals a hand a second.
        Map noWins = Api.played(mvc, who, "SOLO", 2000, 10, 0, 60, 20);
        assertFalse((Boolean) noWins.get("accepted"));
        Map tooFast = Api.played(mvc, who, "SOLO", 900, 100, 0, 60, 20);
        assertFalse((Boolean) tooFast.get("accepted"));
        Map odd = Api.played(mvc, who, "SOLO", ScoreBounds.MAX_CHIPS, 20, 6, 60, 20);
        assertTrue((Boolean) odd.get("accepted"));
        assertTrue((Boolean) odd.get("flagged"));
        assertTrue((Boolean) Api.json(mvc, Api.as(get("/api/me"), who)).get("flagged"));
    }

    @Test
    void aRunCannotLastLongerThanItsTicket() throws Exception {
        String who = Api.player(accounts, "hasty");
        Map early = Api.json(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(Api.ticket(mvc, who, "SOLO"), "SOLO", 5000, 400, 50, 3600, 20)), who));
        assertFalse((Boolean) early.get("accepted"));
        assertEquals(0L, Api.number(Api.json(mvc, Api.as(get("/api/me"), who)), "runs"));
    }
}
