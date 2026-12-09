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
package com.codenameone.examples.plaza;

import com.codename1.backend.Json;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.MockMvc;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.feed.Counters;
import com.codenameone.examples.plaza.network.Presets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;

/// Counters are written in batches, and read as stored plus pending.
@BackendTest
class CountersTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    @Autowired
    private Counters counters;

    private Map counts(String id) throws Exception {
        String body = mvc.perform(get("/api/posts/counts?ids=" + id)).andReturn()
                .getResponse().getContentAsString();
        return (Map) ((List) Json.parse(body)).get(0);
    }

    @Test
    void aReactionIsSeenAtOnceAndSurvivesTheFlush() throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named("forum"))), "counter-admin"));
        String author = People.member(accounts, "counter-author");
        String voter = People.member(accounts, "counter-voter");
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"thread\",\"title\":\"t\",\"text\":\"counted\"}"), author));
        String id = (String) made.get("id");
        counters.flush();
        assertEquals(0L, Calls.number(counts(id), "score"));

        Calls.json(mvc, People.asMember(Calls.body(post("/api/posts/" + id + "/react"),
                "{\"kind\":\"up\",\"on\":true}"), voter));
        // Not written yet, and read as if it were.
        assertEquals(1L, Calls.number(counts(id), "score"));
        counters.flush();
        assertEquals(1L, Calls.number(counts(id), "score"));
        counters.flush();
        assertEquals(1L, Calls.number(counts(id), "score"));
    }
}
