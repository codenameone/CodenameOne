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
package com.codenameone.examples.reel;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.reel.account.Accounts;
import com.codenameone.examples.reel.catalog.Catalog;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a viewer may see is found in one query: ten times the published
/// titles whose only video is a trailer leave
/// the statements and rows of a genre row where they were.
@BackendTest
class ScaleTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Catalog catalog;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void visibleTitlesDoNotGrowWithUnplayableOnesOrTrailers() throws Exception {
        final String me = People.viewer(accounts, "scaleviewer");
        final int shown = catalog.genre(me, "comedy", null).size();
        assertTrue(shown > 0, "the demo catalog has no comedy");
        seed("a", 200);
        long[] first = Scale.measure(() -> assertEquals(shown, catalog.genre(me, "comedy", null).size()));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed("b", 2000);
        assertTrue(count("title", "status = 'PUBLISHED' AND id LIKE 'sc%'") == 2200, "title seed missing");
        long[] second = Scale.measure(() -> assertEquals(shown, catalog.genre(me, "comedy", null).size()));
        assertEquals(first[0], second[0]);
        assertTrue(second[1] <= first[1], second[1] + " rows, was " + first[1]);
    }

    private long count(String table, String where) throws Exception {
        List rs = db.query("SELECT COUNT(*) AS n FROM " + table + " WHERE " + where, new Object[0]);
        return ((Number) ((java.util.Map) rs.get(0)).get("n")).longValue();
    }

    /// `count` published comedies whose only video is a ready trailer.
    private void seed(String tag, int count) throws Exception {
        Scale.copies(db, "Title", "id = 'big-buck-bunny'", count,
                "id", "'sc" + tag + "' || seq.i",
                "name", "'Scale ' || seq.i");
        Scale.copies(db, "Video", "title_id = 'big-buck-bunny'", count,
                "id", "'sc" + tag + "' || seq.i",
                "title_id", "'sc" + tag + "' || seq.i",
                "role", "'TRAILER'");
    }
}
