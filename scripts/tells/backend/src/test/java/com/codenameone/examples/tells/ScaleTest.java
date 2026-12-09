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

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.tells.account.Accounts;
import com.codenameone.examples.tells.api.RunDto;
import com.codenameone.examples.tells.run.Boards;
import com.codenameone.examples.tells.run.Runs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The boards cost what they show, not what the table holds: ten times the
/// runs of other players leaves the statements and rows of a board and of a
/// rank lookup where they were.
@BackendTest
class ScaleTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Runs runs;
    @Autowired
    private Boards boards;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void boardAndRankDoNotGrowWithOtherPlayersRuns() throws Exception {
        final String me = Api.player(accounts, "scaleme");
        long t = System.currentTimeMillis() - Clock.DAY;
        runs.accept(me, "SOLO", new RunDto(null, "SOLO", 5950, 4060, 40, 3600, 20), t);
        // The compiled leg shares one database across test classes, so other
        // players' runs may outrank this one: hold the rank still, not at 1.
        final int start = boards.rank(me, "SOLO");
        seed(me, "a", 200);
        long[] board = Scale.measure(() -> boards.leaderboard(me, "SOLO", "ALL"));
        long[] rank = Scale.measure(() -> assertEquals(start, boards.rank(me, "SOLO")));
        assertTrue(board[0] > 0, "the probe saw no statements");
        seed(me, "b", 2000);
        assertEquals(board[0], Scale.measure(() -> boards.leaderboard(me, "SOLO", "ALL"))[0]);
        assertTrue(Scale.measure(() -> boards.leaderboard(me, "SOLO", "ALL"))[1] <= board[1]);
        long[] rank2 = Scale.measure(() -> assertEquals(start, boards.rank(me, "SOLO")));
        assertEquals(rank[0], rank2[0]);
        assertTrue(rank2[1] <= rank[1]);
    }

    /// `count` runs of distinct players, each scoring below `me`.
    private void seed(String me, String tag, int count) throws Exception {
        Scale.copies(db, "ScoreRun", "username = '" + me + "'", count,
                "id", "'sc" + tag + "' || seq.i",
                "username", "'sc" + tag + "' || seq.i",
                "score", "src.score - 1000 - seq.i");
    }
}
