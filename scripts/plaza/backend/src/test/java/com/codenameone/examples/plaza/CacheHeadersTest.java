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
import com.codenameone.examples.plaza.web.FeedCaching;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.codename1.backend.test.MockMvcRequestBuilders.get;
import static com.codename1.backend.test.MockMvcRequestBuilders.post;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// What a CDN is told about each read: who may keep it, and for how long.
@BackendTest
class CacheHeadersTest {
    @Autowired
    private MockMvc mvc;

    @Autowired
    private Accounts accounts;

    private String header(MockRequestBuilder request, String name) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getHeader(name);
    }

    private String cache(MockRequestBuilder request) throws Exception {
        return header(request, "Cache-Control");
    }

    /// The request as a signed-in app sends it, with a real bearer token.
    private MockRequestBuilder signedIn(MockRequestBuilder request, String who)
            throws Exception {
        String token = SignIn.token(mvc, who, People.PASSWORD);
        return request.header("Host", SignIn.HOST).header("Authorization", "Bearer " + token);
    }

    private String publish(String who, String text) throws Exception {
        Map made = Calls.json(mvc, People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"" + text + "\"}"), who));
        return (String) made.get("id");
    }

    /// An id made at `millis`, in the shape `Ids` makes them.
    private static String idAt(long millis) {
        String hex = Long.toHexString(millis);
        StringBuilder out = new StringBuilder();
        for (int iter = hex.length(); iter < 12; iter++) {
            out.append('0');
        }
        return out.append(hex).append("0000").append("0123456789abcdef").toString();
    }

    @Test
    void everyReadGetsThePolicyOfWhatItDependsOn() throws Exception {
        Calls.json(mvc, People.asAdmin(Calls.body(post("/api/admin/network"),
                Json.write(Presets.named("microblog"))), "cache-admin"));
        String who = People.member(accounts, "cache-writer");
        String first = publish(who, "one");
        String second = publish(who, "two");

        assertEquals(FeedCaching.HEAD, cache(get("/api/feed/latest")));
        assertEquals(FeedCaching.HEAD, cache(signedIn(get("/api/feed/latest"), who)));
        assertEquals(FeedCaching.NEVER_CHANGES,
                cache(get("/api/feed/latest?before=" + idAt(System.currentTimeMillis() - 120000L))));
        assertEquals(FeedCaching.HEAD,
                cache(get("/api/feed/latest?before=" + idAt(System.currentTimeMillis() - 1000L))));

        assertEquals(FeedCaching.HEAD, cache(get("/api/feed/user/" + who)));
        assertEquals(FeedCaching.PERSONAL, cache(signedIn(get("/api/feed/user/" + who), who)));
        assertEquals(FeedCaching.PERSONAL,
                cache(signedIn(get("/api/feed/group/nothing"), who)));
        assertEquals(FeedCaching.RANKED, cache(get("/api/feed/ranked?page=0")));

        assertEquals(FeedCaching.MINE, cache(signedIn(get("/api/feed/home"), who)));
        assertEquals(FeedCaching.MINE, cache(signedIn(get("/api/feed/saved"), who)));
        assertEquals(FeedCaching.MINE, cache(signedIn(get("/api/posts/mine"), who)));

        String ids = first + "," + second;
        assertEquals(FeedCaching.BODIES, cache(get("/api/posts?ids=" + ids)));
        assertEquals("post-" + first + " post-" + second,
                header(get("/api/posts?ids=" + ids), "Surrogate-Key"));
        assertEquals("post-" + first + ",post-" + second,
                header(get("/api/posts?ids=" + ids), "Cache-Tag"));
        assertEquals(FeedCaching.PERSONAL, cache(signedIn(get("/api/posts?ids=" + ids), who)));
        assertEquals(FeedCaching.COUNTS, cache(get("/api/posts/counts?ids=" + ids)));
        assertEquals(FeedCaching.SETTINGS, cache(get("/api/network")));
    }

    @Test
    void writesAndErrorsAreLeftAlone() throws Exception {
        String who = People.member(accounts, "cache-quiet");
        String written = cache(People.asMember(Calls.body(post("/api/posts"),
                "{\"type\":\"post\",\"text\":\"quiet\"}"), who));
        assertTrue(written == null || !written.startsWith("public"), written);
        MockRequestBuilder missing = get("/api/feed/user/nobody-" + System.nanoTime());
        int status = Calls.statusOf(mvc, missing);
        assertTrue(status == 404 || status == 200, "" + status);
        if (status == 404) {
            assertNull(header(get("/api/feed/user/nobody-" + System.nanoTime()), "Surrogate-Key"));
            String error = cache(get("/api/feed/user/nobody-" + System.nanoTime()));
            assertTrue(error == null || !error.startsWith("public"), error);
        }
    }
}
