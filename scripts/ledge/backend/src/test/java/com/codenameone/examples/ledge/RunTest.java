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
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.account.Accounts;
import com.codenameone.examples.ledge.domain.RunTicket;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A run is credited with what the server's own replay of it produced, and
/// only when that replay agrees with what the client claimed.
@BackendTest
class RunTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RunTicketRepository tickets;

    @Test
    void anHonestRunIsReplayedScoredAndPaid() throws Exception {
        String who = Api.player(accounts, "runner");
        Replay.Result r = Api.demo(0);
        assertTrue(r.isComplete());
        Map result = Api.play(mvc, tickets, who, 0);
        assertTrue((Boolean) result.get("accepted"), (String) result.get("message"));
        assertFalse((Boolean) result.get("flagged"));
        assertTrue((Boolean) result.get("newBest"));
        assertEquals(Scoring.points(0, r), Api.number(result, "score"));
        assertEquals((long) r.getTicks(), Api.number(result, "ticks"));
        int stars = Scoring.stars(0, r);
        assertEquals((long) stars, Api.number(result, "stars"));
        long coins = Math.min(100, r.getCoins());
        assertEquals(coins, Api.number(result, "coinsEarned"));
        assertTrue(Api.number(result, "rank") > 0);
        Map me = Api.json(mvc, Api.as(get("/api/me"), who));
        String progress = (String) me.get("progress");
        assertEquals(LevelPack.IDS.length, progress.length());
        assertEquals((char) ('0' + stars), progress.charAt(0));
        assertEquals(1L, Api.number(me, "runs"));
        assertEquals(Accounts.START_COINS + coins, Api.number(me, "coins"));
        // The stored run is a ghost anybody signed in can race.
        Map ghost = Api.json(mvc, Api.as(get("/api/ghost?level=1-1&username=" + who), who));
        assertEquals(LevelPack.demo(0), ghost.get("log"));
        assertEquals(1L, Api.number(ghost, "seed"));
        String stranger = Api.player(accounts, "stranger");
        // A board run is public: a stranger races it too.
        assertEquals(LevelPack.demo(0), Api.json(mvc,
                Api.as(get("/api/ghost?level=1-1&username=" + who), stranger)).get("log"));
        Api.json(mvc, Api.as(get("/api/ghost?level=1-1"), stranger));
        assertEquals(404, Api.statusOf(mvc, Api.as(get("/api/ghost?level=1-1&username=" + stranger),
                stranger)));
    }

    @Test
    void aTamperedLogIsRefused() throws Exception {
        String who = Api.player(accounts, "tamperer");
        Replay.Result r = Api.demo(0);
        String log = LevelPack.demo(0);
        // The first steps held a few ticks longer: the claimed result no longer follows.
        String tampered = "8*40" + log.substring(log.indexOf(','));
        Map refused = Api.submit(mvc, who, Api.pinnedTicket(mvc, tickets, who, "1-1"), tampered,
                r.getTicks(), r.getHash());
        assertFalse((Boolean) refused.get("accepted"));
        assertTrue(((String) refused.get("message")).length() > 0);
        Map garbage = Api.submit(mvc, who, Api.pinnedTicket(mvc, tickets, who, "1-1"), "not a log",
                r.getTicks(), r.getHash());
        assertFalse((Boolean) garbage.get("accepted"));
        assertEquals(0L, Api.number(Api.json(mvc, Api.as(get("/api/me"), who)), "runs"));
    }

    @Test
    void aWrongHashIsRefused() throws Exception {
        String who = Api.player(accounts, "hasher");
        Replay.Result r = Api.demo(0);
        Map refused = Api.submit(mvc, who, Api.pinnedTicket(mvc, tickets, who, "1-1"), LevelPack.demo(0),
                r.getTicks(), r.getHash() + 1);
        assertFalse((Boolean) refused.get("accepted"));
        assertEquals(0L, Api.number(refused, "score"));
        assertEquals(0L, Api.number(Api.json(mvc, Api.as(get("/api/me"), who)), "runs"));
    }

    @Test
    void anUnfinishedRunIsRefused() throws Exception {
        String who = Api.player(accounts, "quitter");
        String log = LevelPack.demo(0);
        int cut = 0;
        for (int i = 0; i < 10; i++) {
            cut = log.indexOf(',', cut + 1);
        }
        String part = log.substring(0, cut);
        Replay.Result r = Scoring.replay(0, 1, part);
        assertFalse(r.isComplete());
        Map refused = Api.submit(mvc, who, Api.pinnedTicket(mvc, tickets, who, "1-1"), part, r.getTicks(),
                r.getHash());
        assertFalse((Boolean) refused.get("accepted"));
        assertTrue(((String) refused.get("message")).contains("exit"));
    }

    @Test
    void aRunCannotBeLongerThanItsTicketIsOld() throws Exception {
        String who = Api.player(accounts, "hasty");
        Replay.Result r = Api.demo(0);
        String token = Api.pinnedTicket(mvc, tickets, who, "1-1");
        Map early = Api.json(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(token, LevelPack.demo(0), r.getTicks(), r.getHash())), who));
        assertFalse((Boolean) early.get("accepted"));
        assertEquals(0L, Api.number(Api.json(mvc, Api.as(get("/api/me"), who)), "runs"));
    }

    @Test
    void aTicketIsGoodOnceForItsOwnerAndUntilItExpires() throws Exception {
        String who = Api.player(accounts, "ticketed");
        Replay.Result r = Api.demo(0);
        String token = Api.pinnedTicket(mvc, tickets, who, "1-1");
        assertTrue((Boolean) Api.submit(mvc, who, token, LevelPack.demo(0), r.getTicks(), r.getHash())
                .get("accepted"));
        assertEquals(409, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(token, LevelPack.demo(0), r.getTicks(), r.getHash())), who)));
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run("no-such-ticket", LevelPack.demo(0), r.getTicks(), r.getHash())), who)));
        // Somebody else's ticket is as good as none.
        String other = Api.player(accounts, "borrower");
        String theirs = Api.pinnedTicket(mvc, tickets, other, "1-1");
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(theirs, LevelPack.demo(0), r.getTicks(), r.getHash())), who)));
        String stale = Api.pinnedTicket(mvc, tickets, who, "1-1");
        RunTicket t = tickets.findById(stale);
        t.setExpiresAt(Instant.ofEpochMilli(System.currentTimeMillis() - 1000));
        tickets.save(t);
        assertEquals(410, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs"),
                Api.run(stale, LevelPack.demo(0), r.getTicks(), r.getHash())), who)));
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/runs/start"),
                "{\"level\":\"9-9\"}"), who)));
    }
}
