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

import java.util.List;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The moderation queue over HTTP: what is reported, and what a moderator
/// does with it.
@BackendTest
class ModerationFlowTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private String text(MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private String publish(String who, String body) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"" + body + "\"}"), who));
        return (String) made.get("id");
    }

    private void report(String who, String kind, String id, String reason) throws Exception {
        Calls.json(mvc, People.asMember(Calls.body(post("/api/reports"), "{\"targetKind\":\""
                + kind + "\",\"targetId\":\"" + id + "\",\"reason\":\"" + reason + "\"}"), who));
    }

    private Map item(String moderator, String id) throws Exception {
        Object queue = Json.parse(text(People.asModerator(get("/api/moderation/reports"),
                moderator)));
        List list = (List) queue;
        for (int iter = 0; iter < list.size(); iter++) {
            Map row = (Map) list.get(iter);
            if (id.equals(row.get("targetId"))) {
                return row;
            }
        }
        return null;
    }

    private Map act(String moderator, String kind, String id, String action) throws Exception {
        return Calls.json(mvc, People.asModerator(Calls.body(post("/api/moderation/" + kind + "/"
                + id), "{\"action\":\"" + action + "\",\"reason\":\"because\"}"), moderator));
    }

    @Test
    void aReportedPostIsHiddenKeptAsATombstoneAndRestored() throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named("microblog"))), "mod-admin"));
        String author = People.member(accounts, "mf-author");
        String mod = People.moderator(accounts, "mf-mod");
        String id = publish(author, "dubious claim");
        report(People.member(accounts, "mf-r1"), "post", id, "spam");
        report(People.member(accounts, "mf-r2"), "post", id, "spam");
        Map line = item(mod, id);
        assertEquals(2L, Calls.number(line, "reports"));
        assertEquals(author, line.get("author"));
        assertEquals("dubious claim", line.get("preview"));
        assertEquals(Boolean.FALSE, line.get("hidden"));
        assertTrue(Json.write(line.get("reasons")).contains("\"spam\""), Json.write(line));

        Map hidden = act(mod, "post", id, "hide");
        assertEquals(Boolean.TRUE, hidden.get("hidden"));
        // Still in the queue, marked hidden, so it can be put back from there.
        assertEquals(Boolean.TRUE, item(mod, id).get("hidden"));
        String body = text(get("/api/posts?ids=" + id));
        assertTrue(body.contains("\"state\":\"hidden\""), body);
        assertFalse(body.contains("dubious claim"), body);
        assertTrue(text(get("/api/feed/latest")).contains(id));
        String notices = text(People.asMember(get("/api/notifications"), author));
        assertTrue(notices.contains("\"moderation\""), notices);

        Map back = act(mod, "post", id, "restore");
        assertEquals(Boolean.FALSE, back.get("hidden"));
        assertEquals(null, item(mod, id));
        assertTrue(text(get("/api/posts?ids=" + id)).contains("dubious claim"));
        // What was decided is on the author's record.
        String record = text(People.asAdmin(get("/api/admin/users/" + author), "mod-admin"));
        assertTrue(record.contains("\"hide\"") && record.contains("\"restore\""), record);
    }

    @Test
    void dismissingClosesTheReportsAndKeepsThePostUp() throws Exception {
        String author = People.member(accounts, "mf-kept");
        String mod = People.moderator(accounts, "mf-mod2");
        String id = publish(author, "fine really");
        report(People.member(accounts, "mf-r3"), "post", id, "other");
        assertEquals(1L, Calls.number(item(mod, id), "reports"));
        act(mod, "post", id, "dismiss");
        assertEquals(null, item(mod, id));
        assertTrue(text(get("/api/posts?ids=" + id)).contains("fine really"));
        assertEquals(422, Calls.statusOf(mvc, People.asModerator(Calls.body(post(
                "/api/moderation/post/" + id), "{\"action\":\"delete\"}"), mod)));
        assertEquals(404, Calls.statusOf(mvc, People.asModerator(Calls.body(post(
                "/api/moderation/post/nothing"), "{\"action\":\"hide\"}"), mod)));
    }

    @Test
    void aReportedAnswerIsHidden() throws Exception {
        String author = People.member(accounts, "mf-talker");
        String mod = People.moderator(accounts, "mf-mod3");
        String id = publish(author, "a post with answers");
        Map comment = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts/" + id
                + "/comments"), "{\"parentId\":\"\",\"text\":\"rude remark\"}"),
                People.member(accounts, "mf-rude")));
        String cid = (String) comment.get("id");
        report(People.member(accounts, "mf-r4"), "comment", cid, "harassment");
        Map line = item(mod, cid);
        assertEquals("comment", line.get("targetKind"));
        assertEquals("rude remark", line.get("preview"));
        assertEquals(Boolean.TRUE, act(mod, "comment", cid, "hide").get("hidden"));
        String answers = text(get("/api/posts/" + id + "/comments"));
        assertFalse(answers.contains("rude remark"), answers);
    }

    @Test
    void aMemberCannotReachTheQueue() throws Exception {
        String member = People.member(accounts, "mf-nosy");
        assertEquals(403, Calls.statusOf(mvc, People.asMember(get("/api/moderation/reports"),
                member)));
        assertEquals(403, Calls.statusOf(mvc, People.asMember(Calls.body(post(
                "/api/moderation/post/x"), "{\"action\":\"hide\"}"), member)));
        assertEquals(401, Calls.statusOf(mvc, get("/api/moderation/reports")));
    }
}
