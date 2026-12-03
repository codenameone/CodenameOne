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
package com.codenameone.examples.brickyard;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.security.SecurityContextHolder;
import com.codename1.backend.security.SecurityContextImpl;
import com.codename1.backend.security.UsernamePasswordAuthenticationToken;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.brickyard.account.Accounts;
import com.codenameone.examples.brickyard.leaderboard.Leaderboards;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A board totals in SQL and reads only the rows it shows: ten times the
/// players on a stat leaves its statements and rows where they were.
@BackendTest
class ScaleTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private Accounts accounts;
    @Autowired
    private Leaderboards leaderboards;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void theBoardDoesNotGrowWithOtherPlayers() throws Exception {
        String owner = Api.player(accounts, "scaleowner");
        final String id = Api.experience(mvc, owner, "PUBLIC", "ALL");
        Api.publishSample(mvc, owner, id);
        String me = Api.player(accounts, "scaletop");
        Api.json(mvc, Api.asEngine(Api.body(post("/api/leaderboards/" + id + "/scores"),
                "{\"stat\":\"Wins\",\"userId\":\"" + me + "\",\"delta\":50}")));
        seed(me, "a", 200);
        // The board is for signed-in players; the service is called directly so
        // the probe sees its statements on this thread.
        SecurityContextHolder.setContext(new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.authenticated(me, null,
                        new java.util.ArrayList())));
        try {
            measureBoard(id, me);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private void measureBoard(final String id, String me) throws Exception {
        long[] first = Scale.measure(() -> assertEquals(10,
                leaderboards.top(id, "Wins", Leaderboards.ALL_TIME, 10).size()));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed(me, "b", 2000);
        assertEquals(2201L, count(id), "the seeded totals are on the board's stat");
        long[] second = Scale.measure(() -> assertEquals(10,
                leaderboards.top(id, "Wins", Leaderboards.ALL_TIME, 10).size()));
        assertEquals(first[0], second[0]);
        assertTrue(second[1] <= first[1], second[1] + " rows, was " + first[1]);
    }

    private long count(String id) throws Exception {
        Object n = ((java.util.Map) db.query("SELECT COUNT(DISTINCT user_id) AS n FROM leaderboard_entry"
                + " WHERE experience_id = ?", new Object[] {id}).get(0)).get("n");
        return ((Number) n).longValue();
    }

    /// `count` players, each with a lower total than `me`.
    private void seed(String me, String tag, int count) throws Exception {
        Scale.copies(db, "LeaderboardEntry", "user_id = '" + me + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "user_id", "'sc" + tag + "' || seq.i",
                "stat_value", "src.stat_value - seq.i");
    }
}
