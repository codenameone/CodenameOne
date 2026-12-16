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
import com.codenameone.examples.plaza.feed.CdnPurger;
import com.codenameone.examples.plaza.feed.LoggingCdnPurger;
import com.codenameone.examples.plaza.network.Presets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The promise that lets an old feed page live in a CDN for a year: a page
/// below a cursor never changes, whatever is published or taken down later.
@BackendTest
class PageImmutabilityTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    @Autowired
    private CdnPurger purger;

    private String text(String url) throws Exception {
        return mvc.perform(get(url)).andReturn().getResponse().getContentAsString();
    }

    private String publish(String who, String text) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"" + text + "\"}"), who));
        return (String) made.get("id");
    }

    @Test
    void aPageBelowACursorIsTheSameAfterPublishingAndRemoving() throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named("microblog"))), "page-admin"));
        // The network allows a member 30 posts an hour.
        String[] writers = {People.member(accounts, "page-writer-a"),
            People.member(accounts, "page-writer-b"), People.member(accounts, "page-writer-c")};
        String who = writers[0];
        for (int iter = 0; iter < 60; iter++) {
            publish(writers[iter % 3], "filler " + iter);
        }
        List head = (List) Json.parseObject(text("/api/feed/latest")).get("ids");
        assertEquals(50, head.size());
        String cursor = (String) head.get(10);
        String url = "/api/feed/latest?before=" + cursor;
        String before = text(url);
        List page = (List) Json.parseObject(before).get("ids");
        assertTrue(page.size() > 10, "" + page.size());
        String doomed = (String) page.get(page.size() / 2);

        for (int iter = 0; iter < 5; iter++) {
            publish(writers[1 + iter % 2], "arrives later " + iter);
        }
        Calls.json(mvc, People.asAdmin(post("/api/posts/" + doomed + "/remove"), "page-admin"));

        assertEquals(before, text(url));
        assertTrue(text(url).contains(doomed));
        String body = text("/api/posts?ids=" + doomed);
        assertTrue(body.contains("\"state\":\"deleted\""), body);
        assertFalse(body.contains("filler"), body);
    }

    @Test
    void takingAPostDownPurgesItsKey() throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named("microblog"))), "purge-admin"));
        String who = People.member(accounts, "purge-writer");
        String id = publish(who, "short lived");
        Calls.json(mvc, People.asMember(post("/api/posts/" + id + "/remove"), who));
        assertTrue(purger instanceof LoggingCdnPurger);
        assertEquals(java.util.Collections.singletonList("post-" + id),
                ((LoggingCdnPurger) purger).last());
    }
}
