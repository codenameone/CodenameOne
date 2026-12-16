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
import com.codename1.backend.test.MockResponse;
import com.codenameone.examples.plaza.account.Accounts;
import com.codenameone.examples.plaza.network.Presets;
import com.codenameone.examples.plaza.web.FeedCaching;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Answer threading, uploads and what closing an account leaves behind.
@BackendTest
class ContentFlowTest {
    /// The signature of a PNG and a few bytes after it; the server stores
    /// what it is given and checks the declared type only.
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private void network(String preset) throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named(preset))), "content-admin"));
    }

    private String text(MockRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }

    private String reply(String who, String postId, String parent) throws Exception {
        return (String) Calls.json(mvc, People.asMember(Calls.body(post("/api/posts/" + postId
                + "/comments"), "{\"parentId\":\"" + parent + "\",\"text\":\"an answer\"}"), who))
                .get("id");
    }

    @Test
    void answersNestToTheConfiguredDepthAndNoFurther() throws Exception {
        network("friends");
        String who = People.member(accounts, "cf-thread");
        String id = (String) Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"status\",\"text\":\"discuss\",\"visibility\":\"PUBLIC\"}"), who))
                .get("id");
        String top = reply(who, id, "");
        String second = reply(who, id, top);
        String third = reply(who, id, second);
        assertEquals(422, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/posts/" + id
                + "/comments"), "{\"parentId\":\"" + third + "\",\"text\":\"too deep\"}"), who)));
        String all = text(get("/api/posts/" + id + "/comments"));
        assertTrue(all.contains(third), all);
        assertFalse(all.contains("too deep"), all);
        network("microblog");
    }

    @Test
    void anUploadIsServedBackForeverFromItsAddress() throws Exception {
        network("microblog");
        String who = People.member(accounts, "cf-uploader");
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/media"),
                "{\"contentType\":\"image/png\",\"dataBase64\":\""
                + Base64.getEncoder().encodeToString(PNG) + "\",\"width\":1,\"height\":1}"), who));
        String url = (String) made.get("url");
        assertTrue(url.startsWith("/api/media/"), url);
        MockResponse served = mvc.perform(get(url)).andReturn().getResponse();
        assertEquals(200, served.getStatus());
        assertTrue(Arrays.equals(PNG, served.getContentAsByteArray()));
        assertTrue(served.getHeader("Cache-Control").contains("s-maxage=31536000"));
        assertEquals(FeedCaching.mediaKey(url.substring("/api/media/".length())),
                served.getHeader("Surrogate-Key"));
        assertEquals("image/png", served.getContentType());
        assertEquals(415, Calls.statusOf(mvc, People.asMember(Calls.body(post("/api/media"),
                "{\"contentType\":\"text/html\",\"dataBase64\":\"AAAA\"}"), who)));
        assertEquals(404, Calls.statusOf(mvc, get("/api/media/0000")));
    }

    @Test
    void closingAnAccountLeavesItsPostsAsTombstones() throws Exception {
        network("microblog");
        String who = People.member(accounts, "cf-leaver");
        String id = (String) Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"my last words\"}"), who)).get("id");
        assertTrue(text(get("/api/posts?ids=" + id)).contains("my last words"));
        Calls.json(mvc, People.asMember(Calls.body(post("/api/account/delete"),
                "{\"password\":\"" + People.PASSWORD + "\"}"), who));
        String body = text(get("/api/posts?ids=" + id));
        assertTrue(body.contains("\"state\":\"deleted\""), body);
        assertFalse(body.contains("my last words"), body);
        assertTrue(text(get("/api/feed/latest")).contains(id));
    }
}
