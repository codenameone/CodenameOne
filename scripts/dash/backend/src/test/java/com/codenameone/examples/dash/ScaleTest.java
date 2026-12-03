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
package com.codenameone.examples.dash;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.dash.account.Accounts;
import com.codenameone.examples.dash.admin.Moderation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The minute's suspension sweep reads the suspensions that ran out, not
/// every player: ten times the players leaves its statements and rows where
/// they were.
@BackendTest
class ScaleTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Moderation moderation;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void liftDoesNotGrowWithPlayers() throws Exception {
        String me = Api.player(accounts, "scaleplayer");
        seed(me, "a", 200);
        // One millisecond past the epoch: no suspension anywhere has run out
        // by then, so the sweep must find nothing however many players exist.
        long[] first = Scale.measure(() -> assertEquals(0, moderation.lift(1L)));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed(me, "b", 2000);
        long[] again = Scale.measure(() -> assertEquals(0, moderation.lift(1L)));
        assertEquals(first[0], again[0]);
        assertTrue(again[1] <= first[1], again[1] + " rows, was " + first[1]);
    }

    /// `count` players who are not suspended.
    private void seed(String from, String tag, int count) throws Exception {
        Scale.copies(db, "Profile", "username = '" + from + "'", count,
                "username", "'scl" + tag + "' || seq.i");
    }
}
