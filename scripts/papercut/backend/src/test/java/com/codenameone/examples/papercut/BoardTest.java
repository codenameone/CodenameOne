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
package com.codenameone.examples.papercut;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.papercut.account.Accounts;
import com.codenameone.examples.papercut.api.RunDto;
import com.codenameone.examples.papercut.run.Boards;
import com.codenameone.examples.papercut.run.DailySeeds;
import com.codenameone.examples.papercut.run.Runs;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The leaderboards' periods, the friends board and the daily sheet.
@BackendTest
class BoardTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Runs runs;
    @Autowired
    private Boards boards;

    /// The board is ranked in SQL now: equal bests go to the earlier run, a
    /// player's weaker runs never take a row, and rank() agrees with the board.
    @Test
    void tiesGoToTheEarlierRunAndRankMatchesTheBoard() throws Exception {
        String early = Api.player(accounts, "tieearly");
        String late = Api.player(accounts, "tielate");
        String low = Api.player(accounts, "tielow");
        long t = System.currentTimeMillis() - 3 * Clock.DAY;
        runs.accept(late, "CLASSIC", new RunDto(null, "CLASSIC", 8200000, 4060, 40, 3600, 20), t + 1000);
        runs.accept(early, "CLASSIC", new RunDto(null, "CLASSIC", 8200000, 4060, 40, 3600, 20), t);
        runs.accept(early, "CLASSIC", new RunDto(null, "CLASSIC", 8200000, 4060, 40, 3600, 20), t + 5000);
        runs.accept(low, "CLASSIC", new RunDto(null, "CLASSIC", 1, 0, 0, 60, 1), t);
        List all = Api.list(mvc, Api.as(get("/api/leaderboard?mode=CLASSIC&period=ALL"), late));
        assertEquals(early, ((Map) all.get(0)).get("username"));
        assertEquals(late, ((Map) all.get(1)).get("username"));
        assertEquals(1, count(all, early));
        assertEquals(1, boards.rank(early, "CLASSIC"));
        assertEquals(2, boards.rank(late, "CLASSIC"));
        int lowRank = boards.rank(low, "CLASSIC");
        assertTrue(lowRank > 2);
        for (Object row : all) {
            if (low.equals(((Map) row).get("username"))) {
                assertEquals((long) lowRank, Api.number((Map) row, "rank"));
            }
        }
        assertEquals(0, boards.rank(Api.player(accounts, "tienone"), "CLASSIC"));
    }

    @Test
    void aBoardKeepsEachPlayersBestWithinItsPeriod() throws Exception {
        String now = Api.player(accounts, "nowplayer");
        String old = Api.player(accounts, "oldtimer");
        Api.submit(mvc, now, "FOLD", 8000000, 3600);
        Api.submit(mvc, now, "FOLD", 7000000, 3600);
        runs.accept(old, "FOLD", new RunDto(null, "FOLD", 8100000, 4060, 40, 3600, 20),
                System.currentTimeMillis() - 20 * Clock.DAY);
        List all = Api.list(mvc, Api.as(get("/api/leaderboard?mode=FOLD&period=ALL"), now));
        assertTrue(all.size() <= 50);
        Map first = (Map) all.get(0);
        Map second = (Map) all.get(1);
        assertEquals(old, first.get("username"));
        assertEquals(now, second.get("username"));
        assertTrue((Boolean) second.get("me"));
        assertEquals(2L, Api.number(second, "rank"));
        assertEquals(1, count(all, now));
        for (String period : new String[] {"WEEK", "TODAY"}) {
            List windowed = Api.list(mvc, Api.as(get("/api/leaderboard?mode=FOLD&period=" + period), now));
            assertEquals(now, ((Map) windowed.get(0)).get("username"));
            assertEquals(0, count(windowed, old));
        }
        assertEquals(400, Api.statusOf(mvc, Api.as(get("/api/leaderboard?mode=CHESS&period=ALL"), now)));
    }

    @Test
    void theFriendsBoardIsTheAskerAndTheirFriends() throws Exception {
        String me = Api.player(accounts, "befriender");
        String pal = Api.player(accounts, "palfriend");
        Api.submit(mvc, me, "CLASSIC", 5000, 60);
        Api.submit(mvc, pal, "CLASSIC", 6000, 60);
        List friends = Api.list(mvc, Api.as(Api.body(post("/api/friends"), "{\"name\":\"palfriend\"}"), me));
        assertEquals(1, friends.size());
        assertEquals(6000L, Api.number((Map) friends.get(0), "bestClassic"));
        assertEquals(400, Api.statusOf(mvc, Api.as(Api.body(post("/api/friends"),
                "{\"name\":\"" + me + "\"}"), me)));
        assertEquals(404, Api.statusOf(mvc, Api.as(Api.body(post("/api/friends"),
                "{\"name\":\"nobody at all\"}"), me)));
        List board = Api.list(mvc, Api.as(get("/api/leaderboard?mode=CLASSIC&period=FRIENDS"), me));
        assertEquals(2, board.size());
        assertEquals(pal, ((Map) board.get(0)).get("username"));
        assertTrue((Boolean) ((Map) board.get(1)).get("me"));
        Api.list(mvc, Api.as(Api.body(post("/api/friends/remove"), "{\"name\":\"" + pal + "\"}"), me));
        assertEquals(1, Api.list(mvc, Api.as(get("/api/leaderboard?mode=CLASSIC&period=FRIENDS"), me)).size());
    }

    @Test
    void theDailySeedIsStableWithinADayAndAnAdminCanPickIt() throws Exception {
        assertEquals("1970-01-01", Clock.date(0));
        assertEquals("2026-11-20", Clock.date(1795132800000L + 3600000L));
        assertEquals(DailySeeds.hashed("2026-11-20"), DailySeeds.hashed("2026-11-20"));
        assertTrue(DailySeeds.hashed("2026-11-20") != DailySeeds.hashed("2026-11-21"));
        String who = Api.player(accounts, "dailyplayer");
        long seed = Api.number(Api.json(mvc, Api.as(get("/api/daily"), who)), "seed");
        assertEquals(seed, Api.number(Api.json(mvc, Api.as(get("/api/daily"), who)), "seed"));
        assertEquals(seed, Api.number(Api.json(mvc, Api.as(Api.body(post("/api/runs/start"),
                "{\"mode\":\"DAILY\"}"), who)), "seed"));
        Map picked = Api.json(mvc, Api.asAdmin(Api.body(post("/api/admin/daily"), "{\"seed\":4242}"),
                "admin@papercut.example"));
        assertEquals(4242L, Api.number(picked, "seed"));
        assertEquals(4242L, Api.number(Api.json(mvc, Api.as(Api.body(post("/api/runs/start"),
                "{\"mode\":\"DAILY\"}"), who)), "seed"));
        Api.submit(mvc, who, "DAILY", 9000000, 3600);
        Map daily = Api.json(mvc, Api.as(get("/api/daily"), who));
        assertEquals(9000000L, Api.number(daily, "myBest"));
        assertEquals(9000000L, Api.number(daily, "topScore"));
        assertEquals("dailyplayer", daily.get("topName"));
        assertTrue(Api.number(daily, "players") > 1);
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
