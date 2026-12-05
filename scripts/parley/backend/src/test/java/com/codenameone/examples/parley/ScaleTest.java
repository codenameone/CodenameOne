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
package com.codenameone.examples.parley;

import com.codename1.backend.DataSource;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.examples.parley.account.Accounts;
import com.codenameone.examples.parley.contact.Contacts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Contact search costs one page of matches, not every account that matches:
/// ten times the matching accounts leaves its statements and rows where they
/// were.
@BackendTest
class ScaleTest {
    @Autowired
    private Accounts accounts;
    @Autowired
    private Contacts contacts;
    @Autowired
    private DataSource db;

    @AfterEach
    void dropSeeds() throws Exception {
        Scale.cleanup(db);
    }

    @Test
    void contactSearchDoesNotGrowWithMatchingAccounts() throws Exception {
        final String me = People.user(accounts, "scaleviewer");
        String target = People.user(accounts, "scalqtarget");
        seed(target, "a", 200);
        long[] first = Scale.measure(() -> assertEquals(20, contacts.search(me, "scalq").size()));
        assertTrue(first[0] > 0, "the probe saw no statements");
        seed(target, "b", 2000);
        long[] again = Scale.measure(() -> assertEquals(20, contacts.search(me, "scalq").size()));
        assertEquals(first[0], again[0]);
        assertTrue(again[1] <= first[1], again[1] + " rows, was " + first[1]);
    }

    /// `count` accounts whose names all start with the searched text.
    private void seed(String from, String tag, int count) throws Exception {
        Scale.copies(db, "Profile", "username = '" + from + "'", count,
                "username", "'scalq" + tag + "' || seq.i",
                "displayName", "'scalq" + tag + "' || seq.i");
    }
}
