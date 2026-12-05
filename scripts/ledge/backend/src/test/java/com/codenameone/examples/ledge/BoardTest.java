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
import com.codename1.gaming.platformer.Replay;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;
import com.codenameone.examples.ledge.repository.RunTicketRepository;
import com.codenameone.examples.ledge.repository.ScoreRunRepository;
import com.codenameone.examples.ledge.run.DailySeeds;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The per-level leaderboards' periods, the friends board and the daily.
@BackendTest
class BoardTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private ScoreRunRepository runs;
    @Autowired
    private RunTicketRepository tickets;

    @Test
    void aBoardKeepsEachPlayersBestOfTheLevelWithinItsPeriod() throws Exception {
        String now = Api.player(accounts, "nowplayer");
        String old = Api.player(accounts, "oldtimer");
        long t = System.currentTimeMillis();
        Api.stored(runs, now, "5-1", 8000000, 3000, t);
        Api.stored(runs, now, "5-1", 7000000, 3100, t);
        Api.stored(runs, old, "5-1", 8100000, 2900, t - 20 * Clock.DAY);
        // Another level's run is on another board.
        Api.stored(runs, old, "4-2", 9900000, 2900, t);
        List all = Api.list(mvc, Api.as(get("/api/leaderboard?level=5-1&period=ALL"), now));
        assertTrue(all.size() <= 50);
        Map first = (Map) all.get(0);
        Map second = (Map) all.get(1);
        assertEquals(old, first.get("username"));
        assertEquals(2900L, Api.number(first, "ticks"));
        assertEquals("scarf-ember", first.get("scarf"));
        assertEquals(now, second.get("username"));
        assertEquals(8000000L, Api.number(second, "score"));
        assertTrue((Boolean) second.get("me"));
        assertEquals(2L, Api.number(second, "rank"));
        assertEquals(1, count(all, now));
        for (String period : new String[] {"WEEK", "TODAY"}) {
            List windowed = Api.list(mvc, Api.as(get("/api/leaderboard?level=5-1&period=" + period), now));
            assertEquals(now, ((Map) windowed.get(0)).get("username"));
            assertEquals(0, count(windowed, old));
        }
        assertEquals(old, ((Map) Api.list(mvc, Api.as(get("/api/leaderboard?level=4-2&period=TODAY"), now))
                .get(0)).get("username"));
        assertEquals(400, Api.statusOf(mvc, Api.as(get("/api/leaderboard?level=9-9&period=ALL"), now)));
    }

    @Test
    void theFriendsBoardIsTheAskerAndTheirFriends() throws Exception {
        String me = Api.player(accounts, "befriender");
        String pal = Api.player(accounts, "palfriend");
        Api.play(mvc, tickets, me, 0);
        long t = System.currentTimeMillis();
        Api.stored(runs, me, "3-3", 5000, 4000, t);
        Api.stored(runs, pal, "3-3", 6000, 4000, t);
        List friends = Api.list(mvc, Api.as(Api.body(post("/api/friends"), "{\"name\":\"palfriend\"}"), me));
        assertEquals(1, friends.size());
        assertEquals(0L, Api.number((Map) friends.get(0), "stars"));
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/friends"),
                "{\"name\":\"" + me + "\"}"), me)));
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/friends"),
                "{\"name\":\"nobody at all\"}"), me)));
        List board = Api.list(mvc, Api.as(get("/api/leaderboard?level=3-3&period=FRIENDS"), me));
        assertEquals(2, board.size());
        assertEquals(pal, ((Map) board.get(0)).get("username"));
        assertTrue((Boolean) ((Map) board.get(1)).get("me"));
        // A friend may race my ghost.
        Api.list(mvc, Api.as(Api.body(post("/api/friends"), "{\"name\":\"" + me + "\"}"), pal));
        Map ghost = Api.json(mvc, Api.as(get("/api/ghost?level=1-1&username=" + me), pal));
        assertEquals(me, ghost.get("username"));
        Api.list(mvc, Api.as(Api.body(post("/api/friends/remove"), "{\"name\":\"" + pal + "\"}"), me));
        assertEquals(1, Api.list(mvc, Api.as(get("/api/leaderboard?level=3-3&period=FRIENDS"), me)).size());
    }

    @Test
    void theDailyIsStableWithinADayAndAnAdminCanPickItsSeed() throws Exception {
        assertEquals("1970-01-01", Clock.date(0));
        assertEquals("2026-11-20", Clock.date(1795132800000L + 3600000L));
        assertEquals(DailySeeds.hashed("2026-11-20"), DailySeeds.hashed("2026-11-20"));
        assertTrue(DailySeeds.hashed("2026-11-20") != DailySeeds.hashed("2026-11-21"));
        String who = Api.player(accounts, "dailyplayer");
        Map daily = Api.json(mvc, Api.as(get("/api/daily"), who));
        long seed = Api.number(daily, "seed");
        String level = (String) daily.get("level");
        assertEquals(LevelPack.IDS[Scoring.dailyLevel(Clock.dayOf(Clock.now()) / Clock.DAY)], level);
        Map ticket = Api.ticket(mvc, who, "daily");
        assertEquals(seed, Api.number(ticket, "seed"));
        assertEquals(level, ticket.get("level"));
        assertTrue((Boolean) ticket.get("daily"));
        Map picked = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/daily"), "{\"seed\":1}"),
                "admin@ledge.example"));
        assertEquals(1L, Api.number(picked, "seed"));
        String token = (String) Api.ticket(mvc, who, "daily").get("token");
        int index = LevelPack.indexOf(level);
        Replay.Result r = Api.demo(index);
        Map result = Api.submit(mvc, who, token, LevelPack.demo(index), r.getTicks(), r.getHash());
        assertTrue((Boolean) result.get("accepted"), (String) result.get("message"));
        assertEquals(Math.min(100, r.getCoins()) + 5L, Api.number(result, "coinsEarned"));
        Map after = Api.json(mvc, Api.as(get("/api/daily"), who));
        assertEquals(Scoring.points(index, r), Api.number(after, "myBest"));
        assertTrue(Api.number(after, "players") >= 1);
        assertEquals(Scoring.points(index, r), Api.number(Api.json(mvc, Api.as(get("/api/me"), who)),
                "bestDaily"));
    }

    private static int count(List board, String username) {
        int n = 0;
        for (Object row : board) {
            if (username.equals(((Map) row).get("username"))) {
                n++;
            }
        }
        return n;
    }
}
