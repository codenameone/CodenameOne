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
import com.codename1.backend.test.MockRequestBuilder;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.network.Presets;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Posting and reading through the HTTP API: what a post is checked against,
/// who may see it, what taking it down leaves, votes and reports.
@BackendTest
class FeedFlowTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private void network(String preset) throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named(preset))), "feed-admin"));
    }

    private String text(MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private String publish(String who, String json) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"), json), who));
        return (String) made.get("id");
    }

    private int publishStatus(String who, String json) throws Exception {
        return Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/posts"), json), who));
    }

    @Test
    void aPostIsPublishedListedAndRead() throws Exception {
        network("microblog");
        String who = People.member(accounts, "ff-writer");
        String id = publish(who, "{\"type\":\"post\",\"text\":\"hello plaza\"}");
        // Visitors read the feed and the post without signing in.
        assertTrue(text(get("/api/feed/latest")).contains(id));
        String body = text(get("/api/posts?ids=" + id));
        assertTrue(body.contains("hello plaza"), body);
        assertTrue(body.contains("\"state\":\"live\""), body);
        assertTrue(text(get("/api/feed/user/" + who)).contains(id));
    }

    @Test
    void aRemovedPostStaysInThePageAsATombstone() throws Exception {
        network("microblog");
        String who = People.member(accounts, "ff-remover");
        String id = publish(who, "{\"type\":\"post\",\"text\":\"regrettable\"}");
        Calls.json(mvc, People.asMember(post("/api/posts/" + id + "/remove"), who));
        assertTrue(text(get("/api/feed/latest")).contains(id));
        String body = text(get("/api/posts?ids=" + id));
        assertTrue(body.contains("\"state\":\"deleted\""), body);
        assertFalse(body.contains("regrettable"), body);
    }

    @Test
    void aFollowersPostIsInvisibleToStrangersAndVisitors() throws Exception {
        network("friends");
        String author = People.member(accounts, "ff-private-author");
        String stranger = People.member(accounts, "ff-stranger");
        String id = publish(author,
                "{\"type\":\"status\",\"text\":\"just us\",\"visibility\":\"FOLLOWERS\"}");
        String url = "/api/posts?ids=" + id;
        assertEquals("[]", text(get(url)).trim());
        assertEquals("[]", text(People.asMember(get(url), stranger)).trim());
        assertTrue(text(People.asMember(get(url), author)).contains("just us"));
        assertFalse(text(get("/api/feed/user/" + author)).contains(id));
    }

    @Test
    void aVoteIsExclusiveAndScoresUpMinusDown() throws Exception {
        network("forum");
        String author = People.member(accounts, "ff-forum-author");
        String voter = People.member(accounts, "ff-voter");
        String id = publish(author,
                "{\"type\":\"thread\",\"title\":\"Which one?\",\"text\":\"Tabs or spaces\"}");
        String react = "/api/posts/" + id + "/react";
        Map up = Calls.json(mvc, People.asMember(Calls.body(post(react),
                "{\"kind\":\"up\",\"on\":true}"), voter));
        assertEquals(1L, Calls.number(up, "score"));
        Map down = Calls.json(mvc, People.asMember(Calls.body(post(react),
                "{\"kind\":\"down\",\"on\":true}"), voter));
        assertEquals(-1L, Calls.number(down, "score"));
        String mine = text(People.asMember(get("/api/posts/mine?ids=" + id), voter));
        assertTrue(mine.contains(id + ":down"), mine);
        assertFalse(mine.contains(id + ":up"), mine);
        assertEquals(400, Calls.statusOf(mvc, People.asMember(Calls.body(post(react),
                "{\"kind\":\"\",\"on\":true}"), voter)));
        assertEquals(422, Calls.statusOf(mvc, People.asMember(Calls.body(post(react),
                "{\"kind\":\"like\",\"on\":true}"), voter)));
    }

    @Test
    void enoughReportsHideAPost() throws Exception {
        network("microblog");
        String author = People.member(accounts, "ff-reported");
        String id = publish(author, "{\"type\":\"post\",\"text\":\"questionable\"}");
        String report = "{\"targetKind\":\"post\",\"targetId\":\"" + id + "\",\"reason\":\"spam\"}";
        for (int iter = 1; iter <= 3; iter++) {
            String who = People.member(accounts, "ff-reporter-" + iter);
            Map count = Calls.json(mvc, People.asMember(Calls.body(post("/api/reports"), report),
                    who));
            assertEquals((long) iter, Calls.number(count, "count"));
        }
        String body = text(get("/api/posts?ids=" + id));
        assertTrue(body.contains("\"state\":\"hidden\""), body);
        assertFalse(body.contains("questionable"), body);
    }

    @Test
    void aPostBreakingItsTypesRulesIsRefused() throws Exception {
        network("microblog");
        String who = People.member(accounts, "ff-rules");
        StringBuilder long281 = new StringBuilder();
        for (int iter = 0; iter < 281; iter++) {
            long281.append('x');
        }
        assertEquals(422, publishStatus(who, "{\"type\":\"post\",\"text\":\"" + long281 + "\"}"));
        assertEquals(422, publishStatus(who, "{\"type\":\"nope\",\"text\":\"hi\"}"));
        // The microblog has no titles, and its announcements are for staff.
        assertEquals(422, publishStatus(who, "{\"type\":\"post\",\"title\":\"t\",\"text\":\"hi\"}"));
        assertEquals(403, publishStatus(who, "{\"type\":\"announcement\",\"text\":\"hi\"}"));
        assertEquals(422, publishStatus(who, "{\"type\":\"post\",\"link\":\"ftp://x\"}"));
    }
}
